package com.github.gbandszxc.yuuka

import android.annotation.SuppressLint
import android.app.UiModeManager
import android.content.Intent
import com.github.gbandszxc.yuuka.browser.DOWNLOADS
import com.github.gbandszxc.yuuka.browser.SOURCE_TAB
import com.github.gbandszxc.yuuka.data.crypto.loginOrigin
import com.github.gbandszxc.yuuka.ui.screens.NotificationSettings
import androidx.lifecycle.compose.LifecycleResumeEffect
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.webkit.MimeTypeMap
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.github.gbandszxc.yuuka.ai.AiModelRole
import com.github.gbandszxc.yuuka.ai.AiRoleBinding
import com.github.gbandszxc.yuuka.browser.WebViewInspector
import com.github.gbandszxc.yuuka.data.db.AccountIds
import com.github.gbandszxc.yuuka.data.repository.ThemeMode
import com.github.gbandszxc.yuuka.data.repository.QuickDialSite
import com.github.gbandszxc.yuuka.data.repository.UserAccount
import com.github.gbandszxc.yuuka.data.repository.UserProfile
import com.github.gbandszxc.yuuka.data.repository.WallpaperSlot
import com.github.gbandszxc.yuuka.i18n.currentUserscriptLocaleTag
import com.github.gbandszxc.yuuka.plugin.PluginIds
import com.github.gbandszxc.yuuka.ui.AppRoute
import com.github.gbandszxc.yuuka.ui.BrowserTool
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceActions
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.workspaceSettings
import com.github.gbandszxc.yuuka.ui.RouteLayerHost
import com.github.gbandszxc.yuuka.ui.RouteTransitionStyle
import com.github.gbandszxc.yuuka.ui.SettingsCategory
import com.github.gbandszxc.yuuka.ui.rememberRouteNavigator
import com.github.gbandszxc.yuuka.ui.browser.BrowserWorkspace
import com.github.gbandszxc.yuuka.ui.browser.HomeEditor
import com.github.gbandszxc.yuuka.ui.browser.ImageSourceDialog
import com.github.gbandszxc.yuuka.ui.browser.isExternalContentUri
import com.github.gbandszxc.yuuka.ui.components.GlassToastPill
import com.github.gbandszxc.yuuka.ui.components.DeleteConfirmDialog
import com.github.gbandszxc.yuuka.ui.components.rememberAppUpdateChecker
import com.github.gbandszxc.yuuka.ui.screens.AiModelsScreen
import com.github.gbandszxc.yuuka.ui.screens.AutofillProfilesScreen
import com.github.gbandszxc.yuuka.ui.screens.BookmarkEditor
import com.github.gbandszxc.yuuka.ui.screens.BookmarksScreen
import com.github.gbandszxc.yuuka.ui.screens.DownloadsScreen
import com.github.gbandszxc.yuuka.ui.screens.HelpFaqScreen
import com.github.gbandszxc.yuuka.ui.screens.HistoryScreen
import com.github.gbandszxc.yuuka.ui.screens.OpenSourceCreditsScreen
import com.github.gbandszxc.yuuka.ui.screens.PluginsScreen
import com.github.gbandszxc.yuuka.ui.screens.PasswordPromptDialog
import com.github.gbandszxc.yuuka.ui.screens.ProfileSyncScreen
import com.github.gbandszxc.yuuka.ui.screens.SettingsCategoryScreen
import com.github.gbandszxc.yuuka.ui.screens.SettingsHostActions
import com.github.gbandszxc.yuuka.ui.screens.SettingsHostState
import com.github.gbandszxc.yuuka.ui.screens.SettingsHubScreen
import com.github.gbandszxc.yuuka.ui.screens.UserscriptInstallDialog
import com.github.gbandszxc.yuuka.ui.screens.UserscriptsScreen
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaMotion
import com.github.gbandszxc.yuuka.ui.theme.YuukaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val app: YuukaApp
        get() = application as YuukaApp

    private var pendingFileChooserCallback: ValueCallback<Array<Uri>>? = null
    private var showImageChooser by mutableStateOf(false)
    private var imageTypes = emptyList<String>()
    private var multipleImages = false
    private var navigateToBrowserTrigger by mutableStateOf(0)
    private var downloadsTrigger by mutableStateOf(0)
    private var exiting = false
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        app.notifications.permissionResult()
    }

    override fun onStart() {
        super.onStart()
        app.tabManager.onUiVisible()
    }

    override fun onResume() {
        super.onResume()
        app.notifications.requestPermission = {
            val notices = app.notifications
            if (!notices.askingPermission && !getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()) {
                notices.askingPermission = true
                lifecycleScope.launch {
                    if (app.repository.claimNotificationPrompt() && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                        permissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    } else notices.permissionResult()
                }
            }
        }
    }

    override fun onPause() {
        app.notifications.requestPermission = null
        super.onPause()
    }

    override fun onStop() {
        app.saveSessionAsync()
        if (!isChangingConfigurations) app.tabManager.onUiHidden()
        super.onStop()
    }

    private fun handleNotification(intent: Intent): Boolean {
        if (intent.action == SOURCE_TAB) {
            app.notifications.openSource(intent.identifier)
            navigateToBrowserTrigger++
            return true
        }
        if (intent.action != DOWNLOADS) return false
        val file = app.downloadCoordinator.downloads.value.firstOrNull {
            it.id == intent.identifier && !it.incognito && it.accountId == app.repository.activeAccountId.value
        }
        app.notifications.clearDownloads()
        if (file == null || !app.downloadCoordinator.openDownloadedFile(this, file)) downloadsTrigger++
        return true
    }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val callback = pendingFileChooserCallback
        if (callback == null) return@registerForActivityResult
        val parsed = if (result.resultCode == RESULT_OK) {
            extractClipDataUris(result.data)
                ?: WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        } else null
        val types = imageTypes
        val uris = parsed?.filter(::isExternalContentUri).orEmpty()
        val selected = if (types.isEmpty() || multipleImages) uris else uris.take(1)
        lifecycleScope.launch {
            val files = if (types.isEmpty()) selected else withContext(Dispatchers.IO) {
                selected.filter { uri ->
                    val mime = runCatching { contentResolver.getType(uri)?.lowercase() }.getOrNull()
                    mime != null && mime.startsWith("image/") && ("image/*" in types || mime in types)
                }
            }
            if (callback !== pendingFileChooserCallback) return@launch
            pendingFileChooserCallback = null
            if (files.size != selected.size) app.showToast(getString(R.string.toast_unsupported_image_skipped))
            callback.onReceiveValue(files.takeIf { it.isNotEmpty() }?.toTypedArray())
        }
    }

    private fun launchFileChooser(intent: Intent?) {
        showImageChooser = false
        if (intent != null) {
            if (runCatching { fileChooserLauncher.launch(intent) }.isSuccess) return
            app.showToast(getString(R.string.toast_file_picker_failed))
        }
        pendingFileChooserCallback?.onReceiveValue(null)
        pendingFileChooserCallback = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        app.bindFileChooserHandler { callback, params ->
            pendingFileChooserCallback?.onReceiveValue(null)
            pendingFileChooserCallback = callback
            val types = params?.acceptTypes.orEmpty().flatMap { it.split(',') }
                .map { it.trim().lowercase() }.filter { it.isNotBlank() }
                .map { type ->
                    if (type.startsWith('.')) MimeTypeMap.getSingleton().getMimeTypeFromExtension(type.drop(1)) ?: type
                    else type
                }.distinct()
            if (params != null && !params.isCaptureEnabled && types.isNotEmpty() && types.all { it.startsWith("image/") } &&
                (params.mode == WebChromeClient.FileChooserParams.MODE_OPEN ||
                    params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE)
            ) {
                multipleImages = params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
                imageTypes = types
                showImageChooser = true
                return@bindFileChooserHandler
            }
            imageTypes = emptyList()
            val intent = runCatching { params?.createIntent() }.getOrNull()
                ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
            launchFileChooser(intent)
        }

        if (savedInstanceState == null) handleNotification(intent)
        val launchUrl = if (savedInstanceState == null) extractLaunchUrl(intent) else null
        lifecycleScope.launch { app.openBrowser(launchUrl) }

        setContent {
            YuukaRootHost(
                app = app,
                isColdStart = savedInstanceState == null,
                navigateToBrowserTrigger = navigateToBrowserTrigger,
                downloadsTrigger = downloadsTrigger,
                onExitApp = ::exitApp,
                imageChooser = {
                    if (showImageChooser) {
                        ImageSourceDialog(
                            onDismiss = { launchFileChooser(null) },
                            onLaunch = ::launchFileChooser,
                            types = imageTypes,
                            multiple = multipleImages,
                        )
                    }
                },
                onThemeModeChanged = { themeMode, useDark ->
                    syncSystemTheme(themeMode, useDark)
                },
                onShareUrl = { title, url ->
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, title)
                        putExtra(Intent.EXTRA_TEXT, url)
                    }
                    runCatching {
                        startActivity(Intent.createChooser(shareIntent, getString(R.string.share_page_chooser)))
                    }
                },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (handleNotification(intent)) return
        val launchUrl = extractLaunchUrl(intent) ?: return
        lifecycleScope.launch { app.openBrowser(launchUrl) }
        navigateToBrowserTrigger++
    }

    private fun exitApp() {
        if (exiting) return
        exiting = true
        lifecycleScope.launch {
            app.prepareExit()
            finishAndRemoveTask()
        }
    }

    override fun onDestroy() {
        app.bindFileChooserHandler(null)
        pendingFileChooserCallback?.onReceiveValue(null)
        pendingFileChooserCallback = null
        super.onDestroy()
        if (exiting && isFinishing) {
            app.tabManager.destroyAll()
            Process.killProcess(Process.myPid())
        }
    }

    private fun syncSystemTheme(themeMode: ThemeMode, useDark: Boolean) {
        val uiModeManager = getSystemService(UiModeManager::class.java)
        val targetNightMode = when (themeMode) {
            ThemeMode.System -> UiModeManager.MODE_NIGHT_AUTO
            ThemeMode.Light -> UiModeManager.MODE_NIGHT_NO
            ThemeMode.Dark -> UiModeManager.MODE_NIGHT_YES
        }
        runCatching { uiModeManager?.setApplicationNightMode(targetNightMode) }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                AndroidColor.TRANSPARENT,
                AndroidColor.TRANSPARENT,
            ) { useDark },
            navigationBarStyle = SystemBarStyle.auto(
                AndroidColor.TRANSPARENT,
                AndroidColor.TRANSPARENT,
            ) { useDark },
        )
    }

    private fun extractLaunchUrl(intent: Intent?): String? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> {
                val uri = intent.data ?: return null
                val scheme = uri.scheme?.lowercase()
                if (scheme == "http" || scheme == "https") uri.toString() else null
            }

            Intent.ACTION_SEND -> {
                if (intent.type != "text/plain") return null
                val raw = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.takeIf { it.isNotEmpty() }
                    ?: return null
                URL_EXTRACT_REGEX.find(raw)?.value ?: raw
            }

            else -> null
        }
    }

    private fun extractClipDataUris(data: Intent?): Array<Uri>? {
        val clip = data?.clipData ?: return null
        if (clip.itemCount <= 0) return null
        return Array(clip.itemCount) { index -> clip.getItemAt(index).uri }
            .filterNotNull()
            .toTypedArray()
            .takeIf { it.isNotEmpty() }
    }

    companion object {
        private val URL_EXTRACT_REGEX = Regex("https?://[^\\s<>\"'\\]\\)]+", RegexOption.IGNORE_CASE)
    }
}

@SuppressLint("UnusedBoxWithConstraintsScope")
@Composable
private fun YuukaRootHost(
    app: YuukaApp,
    isColdStart: Boolean,
    navigateToBrowserTrigger: Int,
    downloadsTrigger: Int,
    onExitApp: () -> Unit,
    imageChooser: @Composable () -> Unit,
    onThemeModeChanged: (ThemeMode, Boolean) -> Unit,
    onShareUrl: (title: String, url: String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val checkAppUpdate = rememberAppUpdateChecker(
        checkOnLaunch = isColdStart,
        onShowToast = { app.showToast(it) },
    )
    val settings by app.repository.settings.collectAsStateWithLifecycle()
    val themeMode by remember(app) { derivedStateOf { settings.themeMode } }
    val motionPreset by remember(app) { derivedStateOf { settings.motionPreset } }
    val tabListMode = remember(app) { derivedStateOf { settings.tabListMode } }
    val tabs by app.tabManager.tabs.collectAsStateWithLifecycle()
    val activeTabId by app.tabManager.activeTabId.collectAsStateWithLifecycle()
    val activeWebView by app.activeWebView.collectAsStateWithLifecycle()
    val quickDials by app.repository.observeQuickDials().collectAsStateWithLifecycle(emptyList())
    val bookmarks by app.repository.observeActiveBookmarks().collectAsStateWithLifecycle(emptyList())
    val history by remember(app) { app.repository.observeHistory(limit = 500) }.collectAsStateWithLifecycle(emptyList())
    val allUserscripts by remember(app.repository) {
        app.repository.observeUserscriptSummaries()
            .map { list -> list.map { it.toSummary() } }
            .flowOn(Dispatchers.Default)
    }.collectAsStateWithLifecycle(emptyList())
    val availableVersions by remember(app) { app.repository.observeScriptUpdates() }.collectAsStateWithLifecycle(emptyMap())
    val pendingUpdates = remember(allUserscripts, availableVersions) {
        allUserscripts.mapNotNull { script ->
            val version = availableVersions[script.id] ?: return@mapNotNull null
            if (script.metadata.checkUrl != null &&
                com.github.gbandszxc.yuuka.userscript.UserscriptMetadataParser.compareVersions(version, script.metadata.version) > 0
            ) script.id to version else null
        }.toMap()
    }
    val menuCommandsByTab by app.userscriptRuntimeBridge.menuCommandsByTab.collectAsStateWithLifecycle()
    val pluginStates by app.pluginHost.states.collectAsStateWithLifecycle()
    val sniffedMediaByTab by app.tabManager.sniffedMediaByTab.collectAsStateWithLifecycle()
    val thumbnailVersion by app.tabManager.thumbnailVersion.collectAsStateWithLifecycle()
    val devToolsLogs by app.tabManager.devtoolsLogs.collectAsStateWithLifecycle()
    val devToolsNetworkByTab by app.tabManager.devtoolsNetworkByTab.collectAsStateWithLifecycle()
    val aiConfigState by app.repository.aiConfigs.states.collectAsStateWithLifecycle()
    val profileVaultState by app.repository.profileVault.states.collectAsStateWithLifecycle()
    val aiTabStates by app.devToolsAgentController.tabStates.collectAsStateWithLifecycle()
    val translateTabStates by app.pageTranslateController.tabStates.collectAsStateWithLifecycle()
    val summaryTabStates by app.pageSummaryController.tabStates.collectAsStateWithLifecycle()
    val autofillTabStates by app.smartAutofillController.tabStates.collectAsStateWithLifecycle()
    val aiUserscriptTabStates by app.aiUserscriptAgent.tabStates.collectAsStateWithLifecycle()
    var pendingBrowserTool by remember { mutableStateOf<Pair<Long, BrowserTool>?>(null) }
    val pickedElement by app.tabManager.pickedElement.collectAsStateWithLifecycle()
    val canReopenClosedTab by app.tabManager.canReopenClosedTab.collectAsStateWithLifecycle()
    val pendingLinkContext by app.pendingLinkContext.collectAsStateWithLifecycle()
    val pendingJsDialog by app.pendingJsDialog.collectAsStateWithLifecycle()
    val fullscreenVideoView by app.fullscreenVideoView.collectAsStateWithLifecycle()
    val pendingUserscriptInstallUrl by app.pendingUserscriptInstallUrl.collectAsStateWithLifecycle()
    val downloads by app.downloadCoordinator.downloads.collectAsStateWithLifecycle()
    var confirmExit by remember { mutableStateOf(false) }
    val accounts by app.repository.observeAccounts().collectAsStateWithLifecycle(emptyList())
    val activeAccount by app.repository.observeActiveAccount().collectAsStateWithLifecycle(
        UserAccount(id = AccountIds.DEFAULT, nickname = "Yuuka"),
    )
    val profile by app.repository.observeUserProfile().collectAsStateWithLifecycle(UserProfile())
    val webDavSummary by app.repository.observeWebDavConfig().collectAsStateWithLifecycle(null)
    val toastMessage by app.toastMessage.collectAsStateWithLifecycle()

    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        ThemeMode.System -> systemDark
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }

    LaunchedEffect(themeMode, useDark) {
        onThemeModeChanged(themeMode, useDark)
    }

    val saveableStateHolder = rememberSaveableStateHolder()
    var tabletSettingsCategory by rememberSaveable { mutableStateOf(SettingsCategory.Appearance) }
    var latestMotion by remember { mutableStateOf<com.github.gbandszxc.yuuka.ui.theme.YuukaMotionSpec?>(null) }
    val navigator = rememberRouteNavigator(saveableStateHolder) {
        latestMotion ?: com.github.gbandszxc.yuuka.ui.theme.YuukaMotionSpec(motionPreset, true)
    }

    LaunchedEffect(navigateToBrowserTrigger) {
        if (navigateToBrowserTrigger > 0) {
            navigator.resetToBrowser(animate = true)
        }
    }

    LaunchedEffect(downloadsTrigger) {
        if (downloadsTrigger > 0) {
            navigator.openSingleTopFromBrowser(AppRoute.Downloads, RouteTransitionStyle.Menu)
        }
    }
    val currentRoute = navigator.currentRoute
    LifecycleResumeEffect(currentRoute) {
        app.notifications.downloadsVisible = currentRoute == AppRoute.Downloads
        app.notifications.browserVisible = currentRoute == AppRoute.Browser
        onPauseOrDispose {
            app.notifications.downloadsVisible = false
            app.notifications.browserVisible = false
        }
    }
    val context = LocalContext.current
    var webViewDiagnostics by remember {
        mutableStateOf(
            com.github.gbandszxc.yuuka.browser.WebViewDiagnostics(
                packageName = null,
                versionName = null,
                versionCode = 0L,
                majorVersion = 0,
                health = com.github.gbandszxc.yuuka.browser.WebViewHealth.Missing,
                primaryAbi = null,
                signingSha256 = null,
                providerType = com.github.gbandszxc.yuuka.browser.WebViewProviderType.Unknown,
                features = emptyMap(),
                isMultiProcessEnabled = false,
            ),
        )
    }

    LaunchedEffect(currentRoute) {
        if (currentRoute is AppRoute.Settings || currentRoute == AppRoute.SettingsDetail(SettingsCategory.WebViewCore)) {
            webViewDiagnostics = withContext(Dispatchers.IO) {
                WebViewInspector.inspectSystemWebView(context)
            }
        }
    }

    fun openUrlInBrowser(url: String, newTab: Boolean = false) {
        navigator.resetToBrowser(animate = true)
        if (newTab) {
            val isIncognito = app.tabManager.activeTab?.isIncognito == true
            app.tabManager.createTab(url = url, isIncognito = isIncognito, switchTo = true)
        } else {
            app.tabManager.openUrlInActiveOrNewTab(url)
        }
    }

    val activeTab = remember(tabs, activeTabId) {
        tabs.firstOrNull { it.id == activeTabId } ?: tabs.firstOrNull()
    }
    val enabledUserscripts = remember(allUserscripts) {
        allUserscripts.filter { it.enabled }
    }
    val menuCommands = remember(menuCommandsByTab, activeTab?.id, activeTab?.isHome, enabledUserscripts) {
        if (activeTab == null || activeTab.isHome) emptyList()
        else menuCommandsByTab[activeTab.id].orEmpty().filter { command ->
            enabledUserscripts.any { it.id == command.scriptId }
        }
    }
    val sniffedMedia = remember(sniffedMediaByTab, activeTab?.id) {
        activeTab?.id?.let { sniffedMediaByTab[it] }.orEmpty()
    }
    val devToolsNetwork = remember(devToolsNetworkByTab, activeTab?.id) {
        activeTab?.id?.let { devToolsNetworkByTab[it] }.orEmpty()
    }
    var editingHome by remember(activeAccount.id) { mutableStateOf(false) }
    var showBookmarkEditor by remember(activeAccount.id, activeTab?.id, activeTab?.url) { mutableStateOf(false) }
    val pageBookmark = remember(activeTab?.url, activeTab?.isHome, bookmarks) {
        val url = activeTab?.url?.trim().orEmpty()
        if (activeTab == null || activeTab.isHome || url.isEmpty()) null
        else bookmarks.firstOrNull { !it.isFolder && it.url == url }
    }

    PredictiveBackHandler(enabled = navigator.canPop) { progress: Flow<BackEventCompat> ->
        navigator.handlePredictiveBack(progress)
    }

    BackHandler(enabled = !navigator.canPop && fullscreenVideoView != null) {
        app.exitFullscreenVideo()
    }

    BackHandler(enabled = !navigator.canPop && fullscreenVideoView == null) {
        val handled = app.tabManager.activeTab?.let { app.tabManager.goBack(it.id) } == true
        if (!handled) (context as? android.app.Activity)?.moveTaskToBack(true)
    }

    YuukaTheme(
        themeMode = themeMode,
        motionPreset = motionPreset,
    ) {
        latestMotion = LocalYuukaMotion.current
        imageChooser()
        val prompt by app.tabManager.passwords.prompt.collectAsStateWithLifecycle()
        prompt?.let { request ->
            if (currentRoute == AppRoute.Browser && request.account == activeAccount.id && request.tab == activeTabId) {
                PasswordPromptDialog(request, app.tabManager.passwords::dismiss) { login ->
                    scope.launch {
                        val result = app.repository.passwords.save(request.account, login)
                        app.showToast(result.message)
                    }
                }
            } else {
                LaunchedEffect(request) { app.tabManager.passwords.dismiss() }
            }
        }
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isCompactWidth = maxWidth < 600.dp
            val slot = WallpaperSlot.forScreen(LocalConfiguration.current.smallestScreenWidthDp, maxWidth > maxHeight)
            val homeSettings by remember(app, slot) {
                derivedStateOf { settings.copy(wallpaperSlot = slot).workspaceSettings() }
            }
            val wallpaperPath by androidx.compose.runtime.produceState<String?>(
                initialValue = null,
                key1 = activeAccount.id,
                key2 = slot,
                key3 = homeSettings.wallpaper.fileName to homeSettings.wallpaper.updatedAt,
            ) {
                value = withContext(Dispatchers.IO) {
                    app.repository.getWallpaperFile(homeSettings.wallpaper.fileName, activeAccount.id)?.absolutePath
                }
            }

            val workspaceState = BrowserWorkspaceState(
                tabs = tabs,
                activeTab = activeTab,
                activeWebView = activeWebView,
                thumbnailProvider = app.tabManager::thumbnailFor,
                transitionFrameProvider = app.tabManager::transitionFrameFor,
                thumbnailVersion = thumbnailVersion,
                settings = homeSettings,
                tabListMode = tabListMode,
                activeAccount = activeAccount,
                homeWallpaperPath = wallpaperPath,
                quickDials = quickDials,
                bookmarks = bookmarks,
                history = history,
                scriptUpdates = pendingUpdates.size,
                menuCommands = menuCommands,
                pluginStates = pluginStates,
                sniffedMedia = sniffedMedia,
                devToolsLogs = devToolsLogs,
                devToolsNetwork = devToolsNetwork,
                aiConfigState = aiConfigState,
                devToolsAiTabState = activeTab?.id?.let { aiTabStates[it] },
                tabTranslateState = activeTab?.id?.let { translateTabStates[it] },
                tabSummaryState = activeTab?.id?.let { summaryTabStates[it] },
                tabAutofillState = activeTab?.id?.let { autofillTabStates[it] },
                tabAiUserscriptState = activeTab?.id?.let { aiUserscriptTabStates[it] },
                profileVaultState = profileVaultState,
                installedUserscripts = allUserscripts,
                pendingBrowserTool = pendingBrowserTool,
                isRouteInteractive = !navigator.canPop,
                pickedElement = pickedElement,
                canReopenClosedTab = canReopenClosedTab,
                isCurrentPageBookmarked = pageBookmark != null,
                isCompactWidth = isCompactWidth,
                pendingLinkContext = pendingLinkContext,
                pendingJsDialog = pendingJsDialog,
                fullscreenVideoView = fullscreenVideoView,
            )

            val workspaceActions = remember(app, activeAccount.id, activeTab?.id, activeTab?.url, pageBookmark) {
                BrowserWorkspaceActions(
                    onNavigateInput = app.tabManager::submitAddress,
                    onGoBack = { app.tabManager.activeTab?.id?.let { app.tabManager.goBack(it) } },
                    onGoForward = { app.tabManager.activeTab?.id?.let { app.tabManager.goForward(it) } },
                    onReload = { app.tabManager.activeTab?.id?.let { app.tabManager.reload(it) } },
                    onStopLoading = { app.tabManager.activeTab?.id?.let { app.tabManager.stopLoading(it) } },
                    onGoHome = {
                        val url = app.repository.settings.value.homeUrl
                        app.tabManager.activeTab?.let { tab ->
                            if (url.isEmpty()) app.tabManager.goHome(tab.id) else app.tabManager.navigate(tab.id, url)
                        }
                    },
                    onToggleIncognito = app.tabManager::toggleIncognito,
                    onCreateTab = { url, isIncognito ->
                        app.tabManager.createTab(url = url, isIncognito = isIncognito, switchTo = true)
                    },
                    onCreateTabInGroup = { group ->
                        app.tabManager.createTab(isIncognito = group.isIncognito, groupName = group.name)
                    },
                    onMoveTab = { id, target -> app.tabManager.moveTab(id, target) },
                    onReorderGroupTabs = app.tabManager::reorderGroupTabs,
                    onMoveTabWithUndo = app.tabManager::moveTab,
                    onGroupTabs = app.tabManager::groupTabs,
                    onRestoreTabLayout = app.tabManager::restoreTabLayout,
                    onRenameGroup = app.tabManager::renameGroup,
                    onSelectTab = { tabId -> app.tabManager.selectTab(tabId) },
                    onCloseTab = { tabId -> app.tabManager.closeTab(tabId) },
                    onReopenClosedTab = { app.tabManager.reopenLastClosedTab() },
                    onCloseTabs = app.tabManager::closeTabs,
                    onToggleDesktopUa = { app.tabManager.activeTab?.id?.let { app.tabManager.toggleDesktopUa(it) } },
                    onToggleBookmark = {
                        if (pageBookmark == null) {
                            showBookmarkEditor = true
                        } else {
                            val accountId = activeAccount.id
                            scope.launch {
                                val removed = app.repository.removePageBookmark(accountId, pageBookmark.id)
                                app.showToast(app.getString(R.string.toast_bookmark_removed)) {
                                    scope.launch {
                                        val ok = app.repository.undoBookmarkRemoval(accountId, pageBookmark.id, removed)
                                        app.showToast(
                                            if (ok) app.getString(R.string.toast_bookmark_restored)
                                            else app.getString(R.string.toast_bookmark_undo_failed),
                                        )
                                    }
                                }
                            }
                        }
                    },
                    onAddQuickDial = { title, url, icon ->
                        scope.launch { app.repository.addQuickDial(title, url, icon) }
                    },
                    onUpdateQuickDial = { id, title, url, icon ->
                        scope.launch { app.repository.updateQuickDial(id, title, url, icon) }
                    },
                    onDeleteQuickDial = { id ->
                        scope.launch { app.repository.deleteQuickDial(id) }
                    },
                    onReorderQuickDials = { orderedIds ->
                        scope.launch { app.repository.reorderQuickDials(orderedIds) }
                    },
                    onEditHome = { editingHome = true },
                    onUpdateSettings = { transform ->
                        scope.launch { app.repository.updateSettings(transform) }
                    },
                    onClearSiteData = app::clearSiteData,
                    onUpdateSite = { host, change ->
                        if (activeTab?.isIncognito == true) {
                            app.tabManager.updatePrivateSite(activeTab.id, host, change)
                        } else {
                            scope.launch { app.repository.updateSite(activeAccount.id, host, change) }
                        }
                    },
                    onClearBrowsingData = app::clearBrowsingData,
                    onSwitchSearchEngine = { engine ->
                        scope.launch {
                            app.repository.updateSettings { it.copy(searchEngine = engine) }
                        }
                    },
                    onFindInPage = { query ->
                        app.tabManager.activeTab?.id?.let { app.tabManager.findInPage(it, query) }
                    },
                    onFindNext = { forward ->
                        app.tabManager.activeTab?.id?.let { app.tabManager.findNext(it, forward) }
                    },
                    onClearFindInPage = {
                        app.tabManager.activeTab?.id?.let { app.tabManager.clearFindInPage(it) }
                    },
                    onInvokeMenuCommand = { commandId ->
                        val wv = app.activeWebView.value
                        if (wv != null) {
                            app.userscriptRuntimeBridge.invokeMenuCommand(wv, commandId)
                        }
                    },
                    onExtractReaderArticle = { onResult ->
                        val tabId = app.tabManager.activeTab?.id
                        if (tabId != null) {
                            app.tabManager.extractReaderArticle(tabId, onResult)
                        } else {
                            onResult(null)
                        }
                    },
                    onEvaluateJavascript = { script, onResult ->
                        val tabId = app.tabManager.activeTab?.id
                        if (tabId != null) {
                            app.tabManager.evaluateJavascript(tabId, script, onResult)
                        } else {
                            onResult(null)
                        }
                    },
                    onExecuteDevToolsConsole = { expr ->
                        app.tabManager.activeTab?.id?.let { app.tabManager.executeDevToolsConsole(it, expr) }
                    },
                    onClearDevToolsLogs = { app.tabManager.clearDevToolsLogs() },
                    onClearDevToolsNetwork = {
                        app.tabManager.activeTab?.id?.let { app.tabManager.clearDevToolsNetwork(it) }
                    },
                    onClearSniffedMedia = {
                        app.tabManager.activeTab?.id?.let { app.tabManager.clearTabSniffedMedia(it) }
                    },
                    onRescanMedia = {
                        app.tabManager.activeTab?.id?.let { app.tabManager.triggerMediaScan(it) }
                    },
                    onEnsureDevToolsInjected = {
                        app.tabManager.activeTab?.id?.let { app.tabManager.ensureDevToolsInjected(it) }
                    },
                    onStartElementPicker = {
                        app.tabManager.activeTab?.id?.let { app.tabManager.startElementPicker(it) }
                    },
                    onStopElementPicker = {
                        app.tabManager.activeTab?.id?.let { app.tabManager.stopElementPicker(it) }
                    },
                    onConsumePickedElement = { app.tabManager.consumePickedElement() },
                    onSendAiMessage = { text ->
                        app.tabManager.activeTab?.id?.let { app.devToolsAgentController.sendMessage(it, text) }
                    },
                    onCancelAiRun = {
                        app.tabManager.activeTab?.id?.let { app.devToolsAgentController.cancelRun(it) }
                    },
                    onRespondAiJsApproval = { toolCallId, decision ->
                        app.tabManager.activeTab?.id?.let {
                            app.devToolsAgentController.respondToApproval(it, toolCallId, decision)
                        }
                    },
                    onSetAiJsApprovalMode = { mode ->
                        app.tabManager.activeTab?.id?.let {
                            app.devToolsAgentController.setApprovalMode(it, mode)
                        }
                    },
                    onSelectAiProfile = { profileId ->
                        scope.launch { app.repository.aiConfigs.selectActive(activeAccount.id, profileId) }
                    },
                    onSelectAiModel = { profileId, model ->
                        scope.launch {
                            val result = app.repository.aiConfigs.updateModel(activeAccount.id, profileId, model, selectActive = true)
                            if (!result.success && result.message.isNotBlank()) app.showToast(result.message)
                        }
                    },
                    onFetchAiModels = { profile ->
                        app.aiLlmClient.fetchModels(profile)
                    },
                    onAttachAiElement = { label, selector ->
                        app.tabManager.activeTab?.id?.let {
                            app.devToolsAgentController.attachPickedElement(it, label, selector)
                        }
                    },
                    onClearAiAttachedElement = {
                        app.tabManager.activeTab?.id?.let {
                            app.devToolsAgentController.clearAttachedElement(it)
                        }
                    },
                    onAttachAiImage = { bitmap ->
                        app.tabManager.activeTab?.id?.let {
                            app.devToolsAgentController.attachUserImage(it, bitmap)
                        }
                    },
                    onAttachAiScreenshot = {
                        app.tabManager.activeTab?.id?.let {
                            app.devToolsAgentController.attachPageScreenshot(it)
                        }
                    },
                    onRemoveAiPendingImage = { imageId ->
                        app.tabManager.activeTab?.id?.let {
                            app.devToolsAgentController.removePendingImage(it, imageId)
                        }
                    },
                    onNewAiSession = {
                        app.tabManager.activeTab?.id?.let {
                            app.devToolsAgentController.startNewSession(it)
                        }
                    },
                    onSelectAiSession = { sessionId ->
                        app.tabManager.activeTab?.id?.let {
                            app.devToolsAgentController.selectSession(it, sessionId)
                        }
                    },
                    onDeleteAiSession = { sessionId ->
                        app.tabManager.activeTab?.id?.let {
                            app.devToolsAgentController.deleteSession(it, sessionId)
                        }
                    },
                    onTranslateStartOrResume = {
                        app.tabManager.activeTab?.id?.let { app.pageTranslateController.startOrResume(it) }
                    },
                    onTranslateRetranslate = {
                        app.tabManager.activeTab?.id?.let { app.pageTranslateController.retranslate(it) }
                    },
                    onTranslateClear = {
                        app.tabManager.activeTab?.id?.let { app.pageTranslateController.clearTab(it) }
                    },
                    onTranslateDisplayMode = { mode ->
                        app.tabManager.activeTab?.id?.let { app.pageTranslateController.setDisplayMode(it, mode) }
                    },
                    onTranslateStylePreset = { preset ->
                        app.tabManager.activeTab?.id?.let { app.pageTranslateController.setStylePreset(it, preset) }
                    },
                    onTranslateColorTheme = { theme ->
                        app.tabManager.activeTab?.id?.let { app.pageTranslateController.setColorTheme(it, theme) }
                    },
                    onTranslateScope = { translateScope ->
                        app.tabManager.activeTab?.id?.let { app.pageTranslateController.setScope(it, translateScope) }
                    },
                    onTranslateGlossaryPass = { enabled ->
                        app.tabManager.activeTab?.id?.let { app.pageTranslateController.setUseGlossaryPass(it, enabled) }
                    },
                    onTranslateTargetLang = { lang ->
                        app.tabManager.activeTab?.id?.let { app.pageTranslateController.setTargetLang(it, lang) }
                    },
                    onTranslateStop = {
                        app.tabManager.activeTab?.id?.let { app.pageTranslateController.stop(it) }
                    },
                    onTranslateAddGlossary = { source, target ->
                        app.tabManager.activeTab?.id?.let {
                            app.pageTranslateController.addGlossaryTerm(it, source, target)
                        }
                    },
                    onTranslateDeleteGlossary = { termId ->
                        app.tabManager.activeTab?.id?.let {
                            app.pageTranslateController.deleteGlossaryTerm(it, termId)
                        }
                    },
                    onSummarySelectMode = { mode ->
                        app.tabManager.activeTab?.id?.let { app.pageSummaryController.summarize(it, mode = mode) }
                    },
                    onSummaryGenerate = { forceRefresh ->
                        app.tabManager.activeTab?.id?.let {
                            app.pageSummaryController.summarize(it, forceRefresh = forceRefresh)
                        }
                    },
                    onSummaryCancel = {
                        app.tabManager.activeTab?.id?.let { app.pageSummaryController.cancel(it) }
                    },
                    onSummaryJumpCitation = { anchorId ->
                        val tabId = app.tabManager.activeTab?.id ?: return@BrowserWorkspaceActions
                        scope.launch { app.pageSummaryController.jumpToCitation(tabId, anchorId) }
                    },
                    onSummaryAskFollowUp = { question ->
                        app.tabManager.activeTab?.id?.let { app.pageSummaryController.askFollowUp(it, question) }
                    },
                    onAutofillSelectProfile = { profileId ->
                        app.tabManager.activeTab?.id?.let { app.smartAutofillController.selectProfile(it, profileId) }
                    },
                    onAutofillPrivacyMode = { mode ->
                        app.tabManager.activeTab?.id?.let { app.smartAutofillController.setPrivacyMode(it, mode) }
                    },
                    onAutofillScan = {
                        app.tabManager.activeTab?.id?.let { app.smartAutofillController.scanAndMatch(it) }
                    },
                    onAutofillToggleProposal = { fieldId ->
                        app.tabManager.activeTab?.id?.let { app.smartAutofillController.toggleProposal(it, fieldId) }
                    },
                    onAutofillUpdateProposal = { fieldId, value ->
                        app.tabManager.activeTab?.id?.let {
                            app.smartAutofillController.updateProposalValue(it, fieldId, value)
                        }
                    },
                    onAutofillApplySelected = {
                        app.tabManager.activeTab?.id?.let { app.smartAutofillController.applySelected(it) }
                    },
                    onAiUserscriptSendMessage = { text ->
                        app.tabManager.activeTab?.id?.let { app.aiUserscriptAgent.sendMessage(it, text) }
                    },
                    onAiUserscriptCancel = {
                        app.tabManager.activeTab?.id?.let { app.aiUserscriptAgent.cancelRun(it) }
                    },
                    onAiUserscriptSelectRepair = { scriptId, scriptName ->
                        app.tabManager.activeTab?.id?.let {
                            app.aiUserscriptAgent.selectRepairScript(it, scriptId, scriptName)
                        }
                    },
                    onAiUserscriptOpenForRepair = { scriptId ->
                        app.tabManager.activeTab?.id?.let { app.aiUserscriptAgent.openForRepair(it, scriptId) }
                    },
                    onAiUserscriptEditableCode = { code ->
                        app.tabManager.activeTab?.id?.let { app.aiUserscriptAgent.updateEditableCode(it, code) }
                    },
                    onAiUserscriptStartPreview = { onSuccess ->
                        app.tabManager.activeTab?.id?.let {
                            app.aiUserscriptAgent.startUserPreview(it, onSuccess)
                        }
                    },
                    onAiUserscriptRevertPreview = {
                        app.tabManager.activeTab?.id?.let { app.aiUserscriptAgent.revertUserPreview(it) }
                    },
                    onAiUserscriptInstall = {
                        app.tabManager.activeTab?.id?.let { app.aiUserscriptAgent.installDraft(it) }
                    },
                    onAiUserscriptClearDraft = {
                        app.tabManager.activeTab?.id?.let { app.aiUserscriptAgent.clearDraft(it) }
                    },
                    onAiUserscriptAttachElement = { label, selector ->
                        app.tabManager.activeTab?.id?.let {
                            app.aiUserscriptAgent.attachPickedElement(it, label, selector)
                        }
                    },
                    onAiUserscriptClearAttachedElement = {
                        app.tabManager.activeTab?.id?.let {
                            app.aiUserscriptAgent.clearAttachedElement(it)
                        }
                    },
                    onAiUserscriptAttachImage = { bitmap ->
                        app.tabManager.activeTab?.id?.let {
                            app.aiUserscriptAgent.attachUserImage(it, bitmap)
                        }
                    },
                    onAiUserscriptAttachScreenshot = {
                        app.tabManager.activeTab?.id?.let {
                            app.aiUserscriptAgent.attachPageScreenshot(it)
                        }
                    },
                    onAiUserscriptRemovePendingImage = { imageId ->
                        app.tabManager.activeTab?.id?.let {
                            app.aiUserscriptAgent.removePendingImage(it, imageId)
                        }
                    },
                    onAiUserscriptNewSession = {
                        app.tabManager.activeTab?.id?.let {
                            app.aiUserscriptAgent.startNewSession(it)
                        }
                    },
                    onAiUserscriptSelectSession = { sessionId ->
                        app.tabManager.activeTab?.id?.let {
                            app.aiUserscriptAgent.selectSession(it, sessionId)
                        }
                    },
                    onAiUserscriptDeleteSession = { sessionId ->
                        app.tabManager.activeTab?.id?.let {
                            app.aiUserscriptAgent.deleteSession(it, sessionId)
                        }
                    },
                    onAiUserscriptSelectModel = { profileId, model ->
                        scope.launch {
                            val result = if (app.repository.aiConfigs.states.value.smartBinding != null) {
                                app.repository.aiConfigs.selectRoleBinding(
                                    activeAccount.id,
                                    AiModelRole.Smart,
                                    AiRoleBinding(profileId, model),
                                )
                            } else {
                                app.repository.aiConfigs.updateModel(activeAccount.id, profileId, model, selectActive = true)
                            }
                            if (!result.success && result.message.isNotBlank()) app.showToast(result.message)
                        }
                    },
                    onConsumePendingBrowserTool = { token ->
                        if (pendingBrowserTool?.first == token) pendingBrowserTool = null
                    },
                    onOpenUrlInNewTab = { url -> openUrlInBrowser(url, newTab = true) },
                    onDownloadMedia = { url, title ->
                        app.notifications.requestPermission?.invoke()
                        app.downloadCoordinator.enqueueDownload(
                            incognito = activeTab?.isIncognito != false,
                            url = url,
                            suggestedFilename = title.takeIf { it.isNotBlank() },
                        )
                        app.showToast(app.getString(R.string.toast_added_to_downloads))
                    },
                    onShareUrl = onShareUrl,
                    onDismissLinkContext = { app.dismissLinkContext() },
                    onDismissJsDialog = { app.dismissJsDialog() },
                    onExitFullscreenVideo = { app.exitFullscreenVideo() },
                    onExitApp = {
                        val active = app.downloadCoordinator.downloads.value.any { it.isActive || it.incognito && it.isUnfinished }
                        if (active) confirmExit = true else onExitApp()
                    },
                    onCaptureThumbnail = { app.tabManager.captureActiveThumbnail() },
                    onOpenRoute = { route -> navigator.push(route, RouteTransitionStyle.Menu) },
                    onShowToast = { msg -> app.showToast(msg) },
                )
            }

            Box(Modifier.fillMaxSize()) {
                BrowserWorkspace(
                    state = workspaceState,
                    actions = workspaceActions,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            LaunchedEffect(isCompactWidth) {
                if (!isCompactWidth) {
                    navigator.collapseSettingsDetailsForTablet()?.let { tabletSettingsCategory = it }
                }
            }

            RouteLayerHost(
                navigator = navigator,
                saveableStateHolder = saveableStateHolder,
                modifier = Modifier.fillMaxSize(),
            ) { entry, isInteractiveTop ->
                val settingsHostState = SettingsHostState(
                    settings = settings,
                    accounts = accounts,
                    activeAccount = activeAccount,
                    profile = profile,
                    webDavSummary = webDavSummary,
                    webViewDiagnostics = webViewDiagnostics,
                    scriptUpdates = pendingUpdates.size,
                    enabledPluginsCount = pluginStates.values.count { it.enabled },
                    aiModelBadge = aiConfigState.activeProfile?.let { it.name.ifBlank { it.model } },
                    autofillProfileCount = profileVaultState.profiles.size,
                    autofillPluginEnabled = pluginStates[PluginIds.AI_AUTOFILL]?.enabled == true,
                    anyAiCachePluginEnabled = PluginIds.AI_CACHE_PLUGIN_IDS.any { pluginStates[it]?.enabled == true },
                    backups = app.repository.backups,
                    notificationSettings = {
                        val access by app.repository.notificationAccess.collectAsStateWithLifecycle()
                        val locale = currentUserscriptLocaleTag()
                        val scriptNames = remember(allUserscripts, locale) {
                            allUserscripts.associate { it.id to it.metadata.displayName(locale) }
                        }
                        if (access.account == activeAccount.id) NotificationSettings(
                            access = access,
                            scripts = scriptNames,
                            currentOrigin = activeTab?.takeUnless { it.isIncognito || it.isHome }?.let { loginOrigin(it.url) },
                        ) { key, enabled ->
                            if (enabled) app.notifications.requestPermission?.invoke()
                            scope.launch { app.repository.setNotificationAccess(access.account, key, enabled) }
                        }
                    },
                )
                val settingsHostActions = SettingsHostActions(
                    onEditHome = workspaceActions.onEditHome,
                    onSwitchAccount = { accountId -> scope.launch { app.switchAccount(accountId) } },
                    onCreateAccount = { nick, avatar -> app.createAndSwitchAccount(nick, avatarBytes = avatar) },
                    onDeleteAccount = { accountId -> app.deleteAccount(accountId) },
                    onUpdateSettings = { transform -> app.repository.updateSettings(transform) },
                    onClearBrowsingData = app::clearBrowsingData,
                    onOpenUrl = { url -> openUrlInBrowser(url, newTab = true) },
                    onRefreshWebViewDiagnostics = {
                        scope.launch {
                            webViewDiagnostics = withContext(Dispatchers.IO) {
                                WebViewInspector.inspectSystemWebView(context)
                            }
                        }
                    },
                    onSaveProfile = app.repository::updateUserProfile,
                    onSaveAvatarBytes = { bytes, name -> app.repository.saveAvatarBytes(bytes, name) },
                    onClearAvatar = { app.repository.clearAvatar() },
                    onSaveWebDavConfig = { input -> app.repository.saveWebDavConfig(input) },
                    onClearWebDavConfig = { app.repository.clearWebDavConfig() },
                    onTestWebDav = { creds -> app.repository.testWebDav(creds) },
                    onCheckAppUpdate = checkAppUpdate,
                    onShowToast = { app.showToast(it) },
                )
                when (val route = entry.route) {
                    AppRoute.Browser -> Unit

                    is AppRoute.Bookmarks -> BookmarksScreen(
                        bookmarks = bookmarks,
                        initialFolderId = route.folderId,
                        onOpenUrl = { url -> openUrlInBrowser(url) },
                        onAddBookmark = { title, url, parentId ->
                            app.repository.addBookmark(title, url, parentId)
                        },
                        onAddFolder = { title, parentId ->
                            app.repository.addFolder(title, parentId)
                        },
                        onUpdateBookmark = app.repository::updateBookmark,
                        onMoveBookmarks = app.repository::moveBookmarks,
                        onDeleteBookmarks = app.repository::deleteBookmarks,
                        onImportHtml = { html, targetParentId ->
                            app.repository.importBookmarksHtml(html, targetParentId)
                        },
                        onExportHtml = {
                            app.repository.exportBookmarksHtml()
                        },
                        onShowToast = { app.showToast(it) },
                        onBack = { navigator.popIfTop(entry.id) },
                        backEnabled = isInteractiveTop,
                    )

                    AppRoute.History -> HistoryScreen(
                        history = remember(app) { app.repository.observeHistory() }
                            .collectAsStateWithLifecycle(emptyList()).value,
                        onOpenUrl = { url -> openUrlInBrowser(url) },
                        onDeleteItem = { id -> app.repository.deleteHistoryItem(id) },
                        onClearAll = { app.repository.clearHistory() },
                        onShowToast = { app.showToast(it) },
                        onBack = { navigator.popIfTop(entry.id) },
                    )

                    AppRoute.Downloads -> DownloadsScreen(
                        downloads = remember(downloads, activeAccount.id, activeTab?.isIncognito) {
                            downloads.filter { it.accountId == activeAccount.id && (!it.incognito || activeTab?.isIncognito == true) }
                        },
                        removedDownloadIds = app.downloadCoordinator::removedDownloadIds,
                        onOpenFile = { record ->
                            app.downloadCoordinator.openDownloadedFile(context, record)
                        },
                        onPauseDownload = { app.downloadCoordinator.pauseDownload(it) },
                        onCancelDownload = { id ->
                            app.downloadCoordinator.cancelDownload(id)
                        },
                        onRetryDownload = { id ->
                            app.downloadCoordinator.retryDownload(id)
                        },
                        onDeleteDownload = { id, deleteFile ->
                            app.downloadCoordinator.deleteDownload(id, deleteFile)
                        },
                        onClearCompleted = {
                            scope.launch { app.clearDownloadHistory(activeAccount.id) }
                        },
                        onShowToast = { app.showToast(it) },
                        onBack = { navigator.popIfTop(entry.id) },
                    )

                    AppRoute.Userscripts -> UserscriptsScreen(
                        scripts = allUserscripts,
                        available = pendingUpdates,
                        interval = settings.scriptCheckInterval,
                        onInterval = { interval ->
                            scope.launch { app.repository.updateSettings { it.copy(scriptCheckInterval = interval) } }
                        },
                        onCheck = { id -> com.github.gbandszxc.yuuka.userscript.ScriptUpdateWorker.check(app, id) },
                        installer = app.userscriptInstaller,
                        onLoadSource = { scriptId ->
                            withContext(Dispatchers.IO) { app.repository.getUserscript(scriptId)?.sourceCode }
                        },
                        onToggleEnabled = { scriptId, enabled ->
                            app.repository.setUserscriptEnabled(scriptId, enabled)
                        },
                        onOpenSource = { openUrlInBrowser(it, newTab = true) },
                        onDeleteScript = { scriptId ->
                            app.repository.deleteUserscript(scriptId)
                        },
                        onShowToast = { app.showToast(it) },
                        onBack = { navigator.popIfTop(entry.id) },
                        onOpenAiCreate = if (pluginStates[PluginIds.AI_USERSCRIPT]?.enabled == true) {
                            {
                                if (activeTab?.isHome != false) {
                                    app.showToast(app.getString(R.string.userscript_ai_open_page_first))
                                } else {
                                    pendingBrowserTool = System.nanoTime() to BrowserTool.AiUserscript()
                                    navigator.resetToBrowser(animate = true)
                                }
                            }
                        } else null,
                        onOpenAiRepair = if (pluginStates[PluginIds.AI_USERSCRIPT]?.enabled == true) {
                            { scriptId ->
                                if (activeTab?.isHome != false) {
                                    app.showToast(app.getString(R.string.userscript_ai_open_page_first))
                                } else {
                                    pendingBrowserTool = System.nanoTime() to BrowserTool.AiUserscript(scriptId)
                                    navigator.resetToBrowser(animate = true)
                                }
                            }
                        } else null,
                    )

                    AppRoute.Plugins, AppRoute.AdBlock -> PluginsScreen(
                        openAdBlock = route == AppRoute.AdBlock,
                        plugins = app.pluginHost.plugins.mapNotNull { pluginStates[it.id] },
                        onTogglePlugin = { id, enabled ->
                            app.setPluginEnabled(id, enabled)
                        },
                        onUpdatePluginConfig = { id, configJson ->
                            app.updatePluginConfig(id, configJson)
                        },
                        onShowToast = { app.showToast(it) },
                        onBack = { navigator.popIfTop(entry.id) },
                        onOpenAdBlock = { navigator.push(AppRoute.AdBlock, RouteTransitionStyle.Settings) },
                        onOpenAutofillProfiles = { navigator.push(AppRoute.AutofillProfiles, RouteTransitionStyle.Settings) },
                    )

                    AppRoute.AiModels -> AiModelsScreen(
                        state = aiConfigState,
                        aiConfigs = app.repository.aiConfigs,
                        llmClient = app.aiLlmClient,
                        aiSyncEnabled = webDavSummary?.syncAiVault == true,
                        anyAiPluginEnabled = PluginIds.AI_FEATURE_IDS.any { pluginStates[it]?.enabled == true },
                        onOpenPlugins = {
                            navigator.push(AppRoute.Plugins, RouteTransitionStyle.Settings)
                        },
                        onOpenSyncSettings = {
                            navigator.push(AppRoute.ProfileSync, RouteTransitionStyle.Settings)
                        },
                        onShowToast = { app.showToast(it) },
                        onBack = { navigator.popIfTop(entry.id) },
                    )

                    AppRoute.AutofillProfiles -> AutofillProfilesScreen(
                        profileVault = app.repository.profileVault,
                        profileSyncEnabled = webDavSummary?.syncProfileVault == true,
                        onOpenSyncSettings = {
                            navigator.push(AppRoute.ProfileSync, RouteTransitionStyle.Settings)
                        },
                        onShowToast = { app.showToast(it) },
                        onBack = { navigator.popIfTop(entry.id) },
                    )

                    AppRoute.Settings -> SettingsHubScreen(
                        hostState = settingsHostState,
                        hostActions = settingsHostActions,
                        isCompactWidth = isCompactWidth,
                        selectedTabletCategory = tabletSettingsCategory,
                        onSelectTabletCategory = { tabletSettingsCategory = it },
                        onOpenCategory = { category ->
                            navigator.push(AppRoute.SettingsDetail(category), RouteTransitionStyle.Settings)
                        },
                        onOpenCredits = {
                            navigator.push(AppRoute.OpenSourceCredits, RouteTransitionStyle.Settings)
                        },
                        onOpenRoute = { next -> navigator.push(next, RouteTransitionStyle.Settings) },
                        onBack = { navigator.popIfTop(entry.id) },
                    )

                    is AppRoute.SettingsDetail -> SettingsCategoryScreen(
                        category = route.category,
                        hostState = settingsHostState,
                        hostActions = settingsHostActions,
                        onOpenRoute = { next -> navigator.push(next, RouteTransitionStyle.Settings) },
                        onBack = { navigator.popIfTop(entry.id) },
                    )

                    AppRoute.OpenSourceCredits -> OpenSourceCreditsScreen(
                        onBack = { navigator.popIfTop(entry.id) },
                        onOpenUrl = { url -> openUrlInBrowser(url, newTab = true) },
                    )

                    AppRoute.ProfileSync -> ProfileSyncScreen(
                        hostState = settingsHostState,
                        hostActions = settingsHostActions,
                        onBack = { navigator.popIfTop(entry.id) },
                    )

                    AppRoute.HelpFaq -> HelpFaqScreen(
                        onBack = { navigator.popIfTop(entry.id) },
                    )
                }
            }
            if (editingHome) androidx.compose.runtime.key(activeAccount.id, slot) {
                HomeEditor(
                    initialSettings = settings.copy(wallpaperSlot = slot),
                    state = workspaceState,
                    actions = workspaceActions,
                    onDismiss = { editingHome = false },
                    source = remember { app.repository.wallpaperSource(activeAccount.id, slot) },
                    onSave = { draft, image, remove -> app.repository.saveHome(activeAccount.id, draft, image, remove) },
                )
            }

            if (showBookmarkEditor && activeTab != null && !activeTab.isHome && activeTab.url.isNotBlank()) {
                BookmarkEditor(
                    heading = stringResource(R.string.bookmark_page_title),
                    bookmarks = bookmarks,
                    initialTitle = activeTab.title.ifBlank { activeTab.url },
                    initialUrl = activeTab.url,
                    initialParent = null,
                    itemId = null,
                    onDismiss = { showBookmarkEditor = false },
                    onSave = { title, url, parentId ->
                        showBookmarkEditor = false
                        if (url != null) scope.launch {
                            app.repository.addBookmark(title, url, parentId)
                            app.showToast(app.getString(R.string.toast_bookmark_added))
                        }
                    },
                    onAddHome = { title, url ->
                        showBookmarkEditor = false
                        val shortcut = quickDials.firstOrNull { it.url == url }
                        scope.launch {
                            if (shortcut == null) app.repository.addQuickDial(title, url)
                            else app.repository.updateQuickDial(shortcut.id, title, url, shortcut.favicon?.takeIf(QuickDialSite::isCustom))
                            app.showToast(
                                if (shortcut == null) app.getString(R.string.toast_added_to_home)
                                else app.getString(R.string.toast_home_icon_updated),
                            )
                        }
                    },
                )
            }

            if (confirmExit) {
                DeleteConfirmDialog(
                    title = stringResource(R.string.exit_download_confirm_title),
                    name = stringResource(R.string.exit_download_confirm_body),
                    confirmLabel = stringResource(R.string.exit_download_confirm_action),
                    onDismiss = { confirmExit = false },
                    onConfirm = {
                        confirmExit = false
                        onExitApp()
                    },
                )
            }

            val localeTag = currentUserscriptLocaleTag()
            UserscriptInstallDialog(
                url = pendingUserscriptInstallUrl,
                installer = app.userscriptInstaller,
                onDismiss = { app.dismissUserscriptInstall() },
                onInstalled = { installed ->
                    app.dismissUserscriptInstall()
                    app.showToast(app.getString(R.string.toast_userscript_installed, installed.metadata.displayName(localeTag)))
                },
                onShowToast = { app.showToast(it) },
            )

            GlassToastPill(
                message = toastMessage?.text,
                actionLabel = stringResource(R.string.common_undo),
                onAction = toastMessage?.takeIf { it.undo != null }?.let { notice -> { app.undoNotice(notice) } },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}
