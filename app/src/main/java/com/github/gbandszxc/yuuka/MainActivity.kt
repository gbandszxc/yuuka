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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.github.gbandszxc.yuuka.browser.WebViewInspector
import com.github.gbandszxc.yuuka.data.db.AccountIds
import com.github.gbandszxc.yuuka.data.repository.ThemeMode
import com.github.gbandszxc.yuuka.data.repository.QuickDialSite
import com.github.gbandszxc.yuuka.data.repository.UserAccount
import com.github.gbandszxc.yuuka.data.repository.UserProfile
import com.github.gbandszxc.yuuka.data.repository.WallpaperSlot
import com.github.gbandszxc.yuuka.i18n.currentUserscriptLocaleTag
import com.github.gbandszxc.yuuka.ui.AppRoute
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceActions
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.browser.BrowserWorkspace
import com.github.gbandszxc.yuuka.ui.browser.HomeEditor
import com.github.gbandszxc.yuuka.ui.browser.ImageSourceDialog
import com.github.gbandszxc.yuuka.ui.browser.isExternalContentUri
import com.github.gbandszxc.yuuka.ui.components.GlassToastPill
import com.github.gbandszxc.yuuka.ui.components.DeleteConfirmDialog
import com.github.gbandszxc.yuuka.ui.components.rememberAppUpdateChecker
import com.github.gbandszxc.yuuka.ui.screens.BookmarkEditor
import com.github.gbandszxc.yuuka.ui.screens.BookmarksScreen
import com.github.gbandszxc.yuuka.ui.screens.DownloadsScreen
import com.github.gbandszxc.yuuka.ui.screens.HelpFaqScreen
import com.github.gbandszxc.yuuka.ui.screens.HistoryScreen
import com.github.gbandszxc.yuuka.ui.screens.PluginsScreen
import com.github.gbandszxc.yuuka.ui.screens.PasswordPromptDialog
import com.github.gbandszxc.yuuka.ui.screens.ProfileSyncScreen
import com.github.gbandszxc.yuuka.ui.screens.SettingsHubScreen
import com.github.gbandszxc.yuuka.ui.screens.UserscriptInstallDialog
import com.github.gbandszxc.yuuka.ui.screens.UserscriptsScreen
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaMotion
import com.github.gbandszxc.yuuka.ui.theme.YuukaTheme
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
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

private enum class RouteTransitionStyle {
    Menu,
    Settings,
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
    val tabs by app.tabManager.tabs.collectAsStateWithLifecycle()
    val activeTabId by app.tabManager.activeTabId.collectAsStateWithLifecycle()
    val activeWebView by app.activeWebView.collectAsStateWithLifecycle()
    val quickDials by app.repository.observeQuickDials().collectAsStateWithLifecycle(emptyList())
    val bookmarks by app.repository.observeActiveBookmarks().collectAsStateWithLifecycle(emptyList())
    val history by remember(app) { app.repository.observeHistory(limit = 500) }.collectAsStateWithLifecycle(emptyList())
    val allUserscripts by remember(app.repository) {
        app.repository.observeUserscripts().map { list -> list.map { it.toInstalledUserscript() } }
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
    val devToolsLogs by app.tabManager.devtoolsLogs.collectAsStateWithLifecycle()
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
    val useDark = when (settings.themeMode) {
        ThemeMode.System -> systemDark
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }

    LaunchedEffect(settings.themeMode, useDark) {
        onThemeModeChanged(settings.themeMode, useDark)
    }

    var routeStack by remember { mutableStateOf<List<AppRoute>>(listOf(AppRoute.Browser)) }
    var routeTransitionDirection by remember { mutableIntStateOf(1) }
    var routeTransitionStyle by remember { mutableStateOf(RouteTransitionStyle.Menu) }
    val saveableStateHolder = rememberSaveableStateHolder()
    fun routeStateKey(route: AppRoute) = route.toString()

    LaunchedEffect(navigateToBrowserTrigger) {
        if (navigateToBrowserTrigger > 0) {
            routeStack.drop(1).forEach {
                saveableStateHolder.removeState(routeStateKey(it))
            }
            routeTransitionDirection = -1
            routeTransitionStyle = RouteTransitionStyle.Menu
            routeStack = listOf(AppRoute.Browser)
        }
    }

    LaunchedEffect(downloadsTrigger) {
        if (downloadsTrigger > 0) {
            routeTransitionDirection = 1
            routeStack = listOf(AppRoute.Browser, AppRoute.Downloads)
        }
    }
    val currentRoute = routeStack.lastOrNull() ?: AppRoute.Browser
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
        mutableStateOf(WebViewInspector.inspectSystemWebView(context))
    }

    LaunchedEffect(currentRoute) {
        if (currentRoute is AppRoute.Settings) {
            webViewDiagnostics = WebViewInspector.inspectSystemWebView(context)
        }
    }

    fun pushRoute(route: AppRoute, style: RouteTransitionStyle = RouteTransitionStyle.Menu) {
        if (route != AppRoute.Browser && routeStack.lastOrNull() != route) {
            routeTransitionDirection = 1
            routeTransitionStyle = style
        } else if (route == AppRoute.Browser && routeStack.size > 1) {
            routeTransitionDirection = -1
            routeTransitionStyle = RouteTransitionStyle.Menu
        }
        routeStack = when {
            route == AppRoute.Browser -> {
                routeStack.drop(1).forEach {
                    saveableStateHolder.removeState(routeStateKey(it))
                }
                listOf(AppRoute.Browser)
            }
            routeStack.lastOrNull() == route -> routeStack
            else -> routeStack + route
        }
    }

    fun popRoute(animate: Boolean = true) {
        if (routeStack.size > 1) {
            routeTransitionDirection = if (animate) -1 else 0
            val popped = routeStack.last()
            saveableStateHolder.removeState(routeStateKey(popped))
            routeStack = routeStack.dropLast(1)
            routeTransitionStyle = if (routeStack.lastOrNull() is AppRoute.Settings) {
                RouteTransitionStyle.Settings
            } else {
                RouteTransitionStyle.Menu
            }
        }
    }

    fun openUrlInBrowser(url: String, newTab: Boolean = false) {
        routeTransitionDirection = -1
        routeTransitionStyle = RouteTransitionStyle.Menu
        routeStack = listOf(AppRoute.Browser)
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
    var editingHome by remember(activeAccount.id) { mutableStateOf(false) }
    var showBookmarkEditor by remember(activeAccount.id, activeTab?.id, activeTab?.url) { mutableStateOf(false) }
    val pageBookmark = remember(activeTab?.url, activeTab?.isHome, bookmarks) {
        val url = activeTab?.url?.trim().orEmpty()
        if (activeTab == null || activeTab.isHome || url.isEmpty()) null
        else bookmarks.firstOrNull { !it.isFolder && it.url == url }
    }

    var predictiveBackProgress by remember { mutableFloatStateOf(0f) }
    var predictiveBackPreview by remember { mutableStateOf<AppRoute?>(null) }

    PredictiveBackHandler(enabled = routeStack.size > 1) { progress: Flow<BackEventCompat> ->
        try {
            progress.collect { event ->
                if (predictiveBackPreview == null) {
                    predictiveBackPreview = routeStack.getOrNull(routeStack.lastIndex - 1)
                    routeTransitionDirection = -1
                }
                predictiveBackProgress = event.progress
            }
            popRoute(animate = false)
            predictiveBackProgress = 0f
            predictiveBackPreview = null
        } catch (ce: CancellationException) {
            predictiveBackProgress = 0f
            predictiveBackPreview = null
            routeTransitionDirection = 1
            throw ce
        }
    }

    BackHandler(enabled = routeStack.size == 1 && fullscreenVideoView != null) {
        app.exitFullscreenVideo()
    }

    BackHandler(enabled = routeStack.size == 1 && fullscreenVideoView == null) {
        val handled = app.tabManager.activeTab?.let { app.tabManager.goBack(it.id) } == true
        if (!handled) (context as? android.app.Activity)?.moveTaskToBack(true)
    }

    YuukaTheme(
        themeMode = settings.themeMode,
        motionPreset = settings.motionPreset,
    ) {
        val motion = LocalYuukaMotion.current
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
            val homeSettings = remember(settings, slot) { settings.copy(wallpaperSlot = slot) }
            val wallpaperPath = remember(activeAccount.id, slot, homeSettings.wallpaper) {
                app.repository.getWallpaperFile(homeSettings.wallpaper.fileName, activeAccount.id)?.absolutePath
            }

            val workspaceState = BrowserWorkspaceState(
                tabs = tabs,
                activeTab = activeTab,
                activeWebView = activeWebView,
                settings = homeSettings,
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
                    onMoveTab = app.tabManager::moveTab,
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
                    onClearBrowsingData = { selection ->
                        app.tabManager.clearWebViewData(selection)
                        scope.launch {
                            if (selection.clearHistory) {
                                app.repository.clearHistory()
                            }
                            if (selection.clearDownloadRecords) {
                                app.clearDownloadHistory(activeAccount.id)
                            }
                        }
                    },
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
                    onClearDevToolsLogs = { app.tabManager.clearDevToolsLogs() },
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
                        val active = app.downloadCoordinator.downloads.value.any { it.isActive }
                        if (active) confirmExit = true else onExitApp()
                    },
                    onCaptureThumbnail = { app.tabManager.captureActiveThumbnail() },
                    onOpenRoute = { route -> pushRoute(route) },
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

            @Composable
            fun RouteSurface(route: AppRoute, outgoing: Boolean) {
                if (route == AppRoute.Browser) return
                saveableStateHolder.SaveableStateProvider(routeStateKey(route)) {
                    val settingsTransition = routeTransitionStyle == RouteTransitionStyle.Settings
                    val backScale = if (outgoing && !settingsTransition && currentRoute != AppRoute.ProfileSync) {
                        1f - predictiveBackProgress * 0.04f
                    } else {
                        1f
                    }
                    val backAlpha = if (outgoing && !settingsTransition) {
                        1f - predictiveBackProgress * 0.04f
                    } else {
                        1f
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = backScale
                                scaleY = backScale
                                alpha = backAlpha
                                transformOrigin = TransformOrigin(0f, 0.5f)
                                translationX = if (outgoing) size.width * predictiveBackProgress else 0f
                            },
                    ) {
                        when (route) {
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
                                onBack = { popRoute() },
                            )

                            AppRoute.History -> HistoryScreen(
                                history = remember(app) { app.repository.observeHistory() }
                                    .collectAsStateWithLifecycle(emptyList()).value,
                                onOpenUrl = { url -> openUrlInBrowser(url) },
                                onDeleteItem = { id -> app.repository.deleteHistoryItem(id) },
                                onClearAll = { app.repository.clearHistory() },
                                onShowToast = { app.showToast(it) },
                                onBack = { popRoute() },
                            )

                            AppRoute.Downloads -> DownloadsScreen(
                                downloads = downloads.filter { it.accountId == activeAccount.id && (!it.incognito || activeTab?.isIncognito == true) },
                                removedDownloadIds = app.downloadCoordinator::removedDownloadIds,
                                onOpenFile = { record ->
                                    app.downloadCoordinator.openDownloadedFile(context, record)
                                },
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
                                onBack = { popRoute() },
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
                                onToggleEnabled = { scriptId, enabled ->
                                    app.repository.setUserscriptEnabled(scriptId, enabled)
                                },
                                onOpenSource = { openUrlInBrowser(it, newTab = true) },
                                onDeleteScript = { scriptId ->
                                    app.repository.deleteUserscript(scriptId)
                                },
                                onShowToast = { app.showToast(it) },
                                onBack = { popRoute() },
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
                                onBack = { popRoute() },
                            )

                            AppRoute.Settings -> SettingsHubScreen(
                                notificationSettings = {
                                    val access by app.repository.notificationAccess.collectAsStateWithLifecycle()
                                    val locale = currentUserscriptLocaleTag()
                                    if (access.account == activeAccount.id) NotificationSettings(
                                        access = access,
                                        scripts = allUserscripts.associate { it.id to it.metadata.displayName(locale) },
                                        currentOrigin = activeTab?.takeUnless { it.isIncognito || it.isHome }?.let { loginOrigin(it.url) },
                                    ) { key, enabled ->
                                        if (enabled) app.notifications.requestPermission?.invoke()
                                        scope.launch { app.repository.setNotificationAccess(access.account, key, enabled) }
                                    }
                                },
                                settings = settings,
                                accounts = accounts,
                                activeAccount = activeAccount,
                                profile = profile,
                                webDavSummary = webDavSummary,
                                webViewDiagnostics = webViewDiagnostics,
                                scriptUpdates = pendingUpdates.size,
                                enabledPluginsCount = pluginStates.values.count { it.enabled },
                                onEditHome = workspaceActions.onEditHome,
                                isCompactWidth = isCompactWidth,
                                onSwitchAccount = { accountId -> scope.launch { app.switchAccount(accountId) } },
                                onCreateAccount = { nick, avatar ->
                                    app.createAndSwitchAccount(nick, avatarBytes = avatar)
                                },
                                onDeleteAccount = { accountId -> app.deleteAccount(accountId) },
                                onUpdateSettings = { transform -> app.repository.updateSettings(transform) },
                                onClearBrowsingData = { selection ->
                                    app.tabManager.clearWebViewData(selection)
                                    scope.launch {
                                        if (selection.clearHistory) {
                                            app.repository.clearHistory()
                                        }
                                        if (selection.clearDownloadRecords) {
                                            app.clearDownloadHistory(activeAccount.id)
                                        }
                                    }
                                },
                                onOpenRoute = { next -> pushRoute(next, RouteTransitionStyle.Settings) },
                                onOpenUrl = { url -> openUrlInBrowser(url, newTab = true) },
                                onRefreshWebViewDiagnostics = {
                                    webViewDiagnostics = WebViewInspector.inspectSystemWebView(context)
                                },
                                onSaveProfile = app.repository::updateUserProfile,
                                onSaveAvatarBytes = { bytes, name ->
                                    app.repository.saveAvatarBytes(bytes, name)
                                },
                                onClearAvatar = { app.repository.clearAvatar() },
                                onSaveWebDavConfig = { presetId, serverUrl, remotePath, username, password, syncSettings, syncBookmarks, syncProfile, syncUserscripts, syncHome, syncHistory ->
                                    app.repository.saveWebDavConfig(
                                        presetId = presetId,
                                        serverUrl = serverUrl,
                                        remotePath = remotePath,
                                        username = username,
                                        password = password,
                                        syncSettings = syncSettings,
                                        syncBookmarks = syncBookmarks,
                                        syncProfile = syncProfile,
                                        syncUserscripts = syncUserscripts,
                                        syncHome = syncHome,
                                        syncHistory = syncHistory,
                                    )
                                },
                                onClearWebDavConfig = { app.repository.clearWebDavConfig() },
                                onTestWebDav = { creds -> app.repository.testWebDav(creds) },
                                backups = app.repository.backups,
                                onCheckAppUpdate = checkAppUpdate,
                                onShowToast = { app.showToast(it) },
                                onBack = { popRoute() },
                                backEnabled = route == currentRoute,
                            )

                            AppRoute.ProfileSync -> ProfileSyncScreen(
                                accounts = accounts,
                                activeAccount = activeAccount,
                                profile = profile,
                                webDavSummary = webDavSummary,
                                onSwitchAccount = { accountId -> scope.launch { app.switchAccount(accountId) } },
                                onCreateAccount = { nick, avatar ->
                                    app.createAndSwitchAccount(nick, avatarBytes = avatar)
                                },
                                onDeleteAccount = { accountId -> app.deleteAccount(accountId) },
                                onSaveProfile = app.repository::updateUserProfile,
                                onSaveAvatarBytes = { bytes, name ->
                                    app.repository.saveAvatarBytes(bytes, name)
                                },
                                onClearAvatar = { app.repository.clearAvatar() },
                                onSaveWebDavConfig = { presetId, serverUrl, remotePath, username, password, syncSettings, syncBookmarks, syncProfile, syncUserscripts, syncHome, syncHistory ->
                                    app.repository.saveWebDavConfig(
                                        presetId = presetId,
                                        serverUrl = serverUrl,
                                        remotePath = remotePath,
                                        username = username,
                                        password = password,
                                        syncSettings = syncSettings,
                                        syncBookmarks = syncBookmarks,
                                        syncProfile = syncProfile,
                                        syncUserscripts = syncUserscripts,
                                        syncHome = syncHome,
                                        syncHistory = syncHistory,
                                    )
                                },
                                onClearWebDavConfig = { app.repository.clearWebDavConfig() },
                                onTestWebDav = { creds -> app.repository.testWebDav(creds) },
                                backups = app.repository.backups,
                                onShowToast = { app.showToast(it) },
                                onBack = { popRoute() },
                            )

                            AppRoute.HelpFaq -> HelpFaqScreen(
                                onBack = { popRoute() },
                            )
                        }
                    }
                }
            }

            if (predictiveBackPreview != null && predictiveBackPreview != currentRoute) {
                Box(Modifier.fillMaxSize()) {
                    RouteSurface(predictiveBackPreview!!, outgoing = false)
                    RouteSurface(currentRoute, outgoing = true)
                }
            } else {
                AnimatedContent(
                    targetState = currentRoute,
                    transitionSpec = {
                        if (routeTransitionDirection == 0) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else if (routeTransitionStyle == RouteTransitionStyle.Settings) {
                            val enterFrom = if (routeTransitionDirection > 0) 1 else -1
                            (fadeIn(motion.effectsTween(160)) + slideInHorizontally(
                                animationSpec = motion.spatialSpring<IntOffset>(),
                                initialOffsetX = { enterFrom * it / 2 },
                            )) togetherWith (fadeOut(motion.effectsTween(140)) + slideOutHorizontally(
                                animationSpec = motion.spatialSpring<IntOffset>(),
                                targetOffsetX = { -enterFrom * it / 2 },
                            ))
                        } else {
                            val enterFrom = if (routeTransitionDirection > 0) 1 else -1
                            val exitTo = -enterFrom
                            if (targetState == AppRoute.Browser && routeTransitionDirection < 0) {
                                EnterTransition.None togetherWith (fadeOut(motion.effectsTween(150)) + slideOutHorizontally(
                                    animationSpec = motion.spatialSpring<IntOffset>(),
                                    targetOffsetX = { exitTo * it / 2 },
                                ) + if (initialState == AppRoute.ProfileSync) {
                                    ExitTransition.None
                                } else {
                                    scaleOut(
                                        animationSpec = motion.spatialSpring(),
                                        targetScale = 0.95f,
                                        transformOrigin = TransformOrigin.Center,
                                    )
                                })
                            } else {
                                (fadeIn(motion.effectsTween(180)) + slideInHorizontally(
                                    animationSpec = motion.spatialSpring<IntOffset>(),
                                    initialOffsetX = { enterFrom * it / 2 },
                                ) + scaleIn(
                                    animationSpec = motion.spatialSpring(),
                                    initialScale = 0.95f,
                                    transformOrigin = TransformOrigin.Center,
                                )) togetherWith (fadeOut(motion.effectsTween(150)) + slideOutHorizontally(
                                    animationSpec = motion.spatialSpring<IntOffset>(),
                                    targetOffsetX = { exitTo * it / 2 },
                                ) + scaleOut(
                                    animationSpec = motion.spatialSpring(),
                                    targetScale = 0.95f,
                                    transformOrigin = TransformOrigin.Center,
                                ))
                            }
                        }
                    },
                    label = "route-overlay",
                    modifier = Modifier.fillMaxSize(),
                ) { route -> RouteSurface(route, outgoing = false) }
            }
            if (editingHome) androidx.compose.runtime.key(activeAccount.id, slot) {
                HomeEditor(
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
