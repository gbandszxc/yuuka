package com.github.gbandszxc.yuuka

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.webkit.WebViewFeature
import androidx.work.await
import com.github.gbandszxc.yuuka.ai.DevToolsAgentController
import com.github.gbandszxc.yuuka.ai.OkHttpAiLlmClient
import com.github.gbandszxc.yuuka.ai.SessionImageStore
import com.github.gbandszxc.yuuka.ai.WebPageBridge
import com.github.gbandszxc.yuuka.ai.browserTabPageBridge
import java.io.File
import com.github.gbandszxc.yuuka.ai.autofill.SmartAutofillController
import com.github.gbandszxc.yuuka.ai.summary.PageSummaryController
import com.github.gbandszxc.yuuka.ai.translate.PageTranslateController
import com.github.gbandszxc.yuuka.ai.userscript.AiUserscriptAgent
import com.github.gbandszxc.yuuka.browser.BrowserTabHostCallbacks
import com.github.gbandszxc.yuuka.browser.BrowserTabManager
import com.github.gbandszxc.yuuka.browser.DownloadCoordinator
import com.github.gbandszxc.yuuka.browser.DownloadPersistenceSink
import com.github.gbandszxc.yuuka.browser.DownloadRecord
import com.github.gbandszxc.yuuka.browser.DownloadRanges
import com.github.gbandszxc.yuuka.data.crypto.SecretCrypto
import com.github.gbandszxc.yuuka.browser.DownloadStatus
import com.github.gbandszxc.yuuka.browser.UserscriptWebViewBridge
import com.github.gbandszxc.yuuka.browser.WebJsDialogRequest
import com.github.gbandszxc.yuuka.browser.WebLinkContextTarget
import com.github.gbandszxc.yuuka.browser.clearSiteData
import com.github.gbandszxc.yuuka.browser.restoreTab
import com.github.gbandszxc.yuuka.data.db.AccountIds
import com.github.gbandszxc.yuuka.data.db.DownloadEntity
import com.github.gbandszxc.yuuka.data.db.SessionTabEntity
import com.github.gbandszxc.yuuka.data.db.UserscriptEntity
import com.github.gbandszxc.yuuka.data.db.UserscriptResourceEntity
import com.github.gbandszxc.yuuka.data.repository.ClearDataSelection
import com.github.gbandszxc.yuuka.data.repository.SearchEngine
import com.github.gbandszxc.yuuka.data.repository.StartupMode
import com.github.gbandszxc.yuuka.data.repository.ThemeMode
import com.github.gbandszxc.yuuka.data.repository.UserAccount
import com.github.gbandszxc.yuuka.data.repository.UserAgentMode
import com.github.gbandszxc.yuuka.data.repository.YuukaRepository
import com.github.gbandszxc.yuuka.i18n.AppLocale
import com.github.gbandszxc.yuuka.plugin.PluginHost
import com.github.gbandszxc.yuuka.plugin.PluginSavedState
import com.github.gbandszxc.yuuka.userscript.CachedUserscriptResource
import com.github.gbandszxc.yuuka.userscript.InstalledUserscript
import com.github.gbandszxc.yuuka.userscript.UserscriptHostActions
import com.github.gbandszxc.yuuka.userscript.UserscriptInstaller
import com.github.gbandszxc.yuuka.userscript.UserscriptMetadata
import com.github.gbandszxc.yuuka.userscript.UserscriptMetadataParser
import com.github.gbandszxc.yuuka.userscript.UserscriptResourceSpec
import com.github.gbandszxc.yuuka.userscript.UserscriptRunAt
import com.github.gbandszxc.yuuka.userscript.UserscriptRuntimeBridge
import com.github.gbandszxc.yuuka.userscript.UserscriptStore
import com.github.gbandszxc.yuuka.userscript.UserscriptSummary
import com.github.gbandszxc.yuuka.userscript.UserscriptUrlMatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import com.github.gbandszxc.yuuka.userscript.ScriptUpdateWorker
import android.content.ComponentCallbacks2
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject

class AppNotice(val text: String, val undo: (() -> Unit)?)

class YuukaApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val browserMutex = Mutex()

    lateinit var repository: YuukaRepository
        private set
    lateinit var pluginHost: PluginHost
        private set
    val notifications by lazy { com.github.gbandszxc.yuuka.browser.YuukaNotifications(this) }
    lateinit var downloadCoordinator: DownloadCoordinator
        private set
    lateinit var userscriptStore: UserscriptStore
        private set
    lateinit var userscriptInstaller: UserscriptInstaller
        private set
    lateinit var userscriptRuntimeBridge: UserscriptRuntimeBridge
        private set
    lateinit var tabManager: BrowserTabManager
        private set
    val aiLlmClient by lazy { OkHttpAiLlmClient() }
    lateinit var sessionImageStore: SessionImageStore
        private set
    lateinit var devToolsAgentController: DevToolsAgentController
        private set
    lateinit var pageTranslateController: PageTranslateController
        private set
    lateinit var pageSummaryController: PageSummaryController
        private set
    lateinit var smartAutofillController: SmartAutofillController
        private set
    lateinit var aiUserscriptAgent: AiUserscriptAgent
        private set

    @Volatile
    private var enabledUserscriptsCache: List<UserscriptSummary> = emptyList()

    private val _activeWebView = MutableStateFlow<WebView?>(null)
    val activeWebView: StateFlow<WebView?> = _activeWebView.asStateFlow()

    private val _pendingLinkContext = MutableStateFlow<WebLinkContextTarget?>(null)
    val pendingLinkContext: StateFlow<WebLinkContextTarget?> = _pendingLinkContext.asStateFlow()

    private val _pendingJsDialog = MutableStateFlow<WebJsDialogRequest?>(null)
    val pendingJsDialog: StateFlow<WebJsDialogRequest?> = _pendingJsDialog.asStateFlow()

    private val _fullscreenVideoView = MutableStateFlow<View?>(null)
    val fullscreenVideoView: StateFlow<View?> = _fullscreenVideoView.asStateFlow()

    private val _pendingUserscriptInstallUrl = MutableStateFlow<String?>(null)
    val pendingUserscriptInstallUrl: StateFlow<String?> = _pendingUserscriptInstallUrl.asStateFlow()

    private val _toastMessage = MutableStateFlow<AppNotice?>(null)
    val toastMessage: StateFlow<AppNotice?> = _toastMessage.asStateFlow()

    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var fileChooserHandler: ((ValueCallback<Array<Uri>>?, WebChromeClient.FileChooserParams?) -> Unit)? = null
    private var toastJob: Job? = null
    private var previousTabIds: Set<String> = emptySet()
    private var previousTabUrls: Map<String, String> = emptyMap()

    override fun onCreate() {
        super.onCreate()
        repository = YuukaRepository.getInstance(this)
        pluginHost = PluginHost.createFromContext(this)
        appScope.launch {
            repository.awaitInitialized()
            val overrideLanguage = AppLocale.readSystemOverride(this@YuukaApp)
            val currentLanguage = repository.getCurrentSettings(repository.activeAccountId.value).appLanguage
            if (overrideLanguage != currentLanguage) {
                repository.updateSettings { it.copy(appLanguage = overrideLanguage) }
            }
        }

        val downloadSink = object : DownloadPersistenceSink {
            override suspend fun upsertDownload(record: DownloadRecord) {
                repository.upsertDownload(record.toEntity(), record.accountId)
            }

            override suspend fun loadDownloads(account: String) =
                repository.getDownloads(account).map { it.toRecord(account) }

            override suspend fun deleteDownload(id: String, account: String) {
                repository.deleteDownload(id, account)
            }
        }
        downloadCoordinator = DownloadCoordinator(
            context = this,
            account = { repository.activeAccountId.value },
            onTransfer = notifications::transfer,
            persistenceSink = downloadSink,
            settingsFor = { owner -> repository.getCurrentSettings(owner).downloads },
            scope = appScope,
        )

        userscriptStore = object : UserscriptStore {
            override suspend fun getAllScripts(): List<InstalledUserscript> =
                repository.getUserscripts().map { it.toInstalledUserscript() }

            override suspend fun getEnabledScripts(): List<InstalledUserscript> =
                repository.getEnabledUserscripts().map { it.toInstalledUserscript() }

            override suspend fun getScript(scriptId: String): InstalledUserscript? =
                repository.getUserscript(scriptId)?.toInstalledUserscript()

            override suspend fun saveScript(script: InstalledUserscript) {
                repository.saveUserscript(script.toEntity())
            }

            override suspend fun deleteScript(scriptId: String) {
                repository.deleteUserscript(scriptId)
            }

            override suspend fun setScriptEnabled(scriptId: String, enabled: Boolean) {
                repository.setUserscriptEnabled(scriptId, enabled)
            }

            override suspend fun getValues(scriptId: String): Map<String, String> =
                repository.getUserscriptValues(scriptId)

            override suspend fun getValuesBatch(scriptIds: List<String>): Map<String, Map<String, String>> =
                repository.getUserscriptValuesBatch(scriptIds)

            override suspend fun setValue(scriptId: String, key: String, valueJson: String) {
                repository.setUserscriptValue(scriptId, key, valueJson)
            }

            override suspend fun deleteValue(scriptId: String, key: String) {
                repository.deleteUserscriptValue(scriptId, key)
            }

            override suspend fun getCachedResources(scriptId: String): List<CachedUserscriptResource> {
                return repository.getUserscriptResources(scriptId).map {
                    CachedUserscriptResource(
                        scriptId = it.scriptId,
                        name = it.name,
                        url = it.url,
                        kind = it.kind,
                        contentText = it.contentText,
                        dataUri = it.dataUri,
                    )
                }
            }

            override suspend fun getCachedResourcesBatch(
                scriptIds: List<String>,
            ): Map<String, List<CachedUserscriptResource>> {
                return repository.getUserscriptResourcesBatch(scriptIds).mapValues { (_, list) ->
                    list.map {
                        CachedUserscriptResource(
                            scriptId = it.scriptId,
                            name = it.name,
                            url = it.url,
                            kind = it.kind,
                            contentText = it.contentText,
                            dataUri = it.dataUri,
                        )
                    }
                }
            }

            override suspend fun replaceCachedResources(
                scriptId: String,
                resources: List<CachedUserscriptResource>,
            ) {
                val now = System.currentTimeMillis()
                repository.replaceUserscriptResources(
                    scriptId = scriptId,
                    resources = resources.map {
                        UserscriptResourceEntity(
                            scriptId = scriptId,
                            name = it.name,
                            url = it.url,
                            kind = it.kind,
                            contentText = it.contentText,
                            dataUri = it.dataUri,
                            updatedAt = now,
                        )
                    },
                )
            }
        }
        userscriptInstaller = UserscriptInstaller(userscriptStore)
        appScope.launch {
            repository.settings
                .map { it.appLanguage }
                .distinctUntilChanged()
                .collect { language ->
                    withContext(Dispatchers.Main.immediate) {
                        AppLocale.sync(this@YuukaApp, language)
                    }
                }
        }
        appScope.launch {
            var hadScheduledInterval = false
            repository.settings.map { it.scriptCheckInterval }.distinctUntilChanged().collect {
                if (it.hours > 0L || hadScheduledInterval) {
                    hadScheduledInterval = it.hours > 0L
                    ScriptUpdateWorker.schedule(this@YuukaApp, it.hours)
                }
            }
        }

        val hostActions = object : UserscriptHostActions {
            override fun openTab(url: String, active: Boolean) {
                mainHandler.post {
                    val isIncognito = tabManager.activeTab?.isIncognito == true
                    tabManager.createTab(url = url, isIncognito = isIncognito, switchTo = active)
                }
            }

            override fun isPrivateTab(tabId: String) =
                tabManager.tabs.value.firstOrNull { it.id == tabId }?.isIncognito != false

            override fun downloadCookie(url: String, incognito: Boolean) =
                tabManager.activeCookieManager(incognito).getCookie(url)

            override fun setDownloadCookie(url: String, incognito: Boolean, setCookieHeader: String) {
                tabManager.activeCookieManager(incognito).setCookie(url, setCookieHeader)
            }

            override suspend fun downloadUrl(
                incognito: Boolean,
                url: String,
                filename: String,
                headers: Map<String, String>,
                onProgress: (Long, Long) -> Unit,
            ): Result<Unit> {
                return downloadCoordinator.downloadFromUrl(
                    incognito = incognito,
                    url = url,
                    suggestedFilename = filename,
                    headers = headers,
                    onProgress = onProgress,
                ).map { }
            }

            override suspend fun downloadBlob(
                incognito: Boolean,
                base64Data: String,
                mimeType: String,
                filename: String,
            ): Result<Unit> {
                return downloadCoordinator.saveBlob(
                    incognito = incognito,
                    base64Data = base64Data,
                    mimeType = mimeType,
                    filename = filename,
                ).map { }
            }

            override fun copyToClipboard(text: String) {
                val cm = getSystemService(ClipboardManager::class.java)
                cm?.setPrimaryClip(ClipData.newPlainText("Yuuka", text))
                showToast(getString(R.string.toast_copied_clipboard))
            }

            override fun showNotification(tabId: String, scriptId: String, title: String, text: String) {
                val cleanTitle = title.trim()
                val cleanText = text.trim()
                val message = when {
                    cleanTitle.isNotEmpty() && cleanText.isNotEmpty() ->
                        getString(R.string.notification_title_text_sep, cleanTitle, cleanText)
                    cleanTitle.isNotEmpty() -> cleanTitle
                    else -> cleanText
                }
                if (message.isNotEmpty()) {
                    if (!notifications.script(tabId, scriptId, message)) showToast(message)
                }
            }
        }
        userscriptRuntimeBridge = UserscriptRuntimeBridge(
            store = userscriptStore,
            hostActions = hostActions,
            activeAccountId = repository.activeAccountId,
            scope = appScope,
            localeTagProvider = {
                AppLocale.userscriptLocaleTag(AppLocale.activeLocale(this@YuukaApp))
            },
        )

        val tabCallbacks = object : BrowserTabHostCallbacks {
            override fun onAttachWebViewToTab(tabId: String, webView: WebView) {
                if (_activeWebView.value !== webView) dismissLinkContext()
                _activeWebView.value = webView
            }

            override fun onDetachWebViewFromTab(tabId: String, webView: WebView) {
                if (_activeWebView.value === webView) {
                    dismissLinkContext()
                    _activeWebView.value = null
                }
            }

            override fun onPageVisited(url: String, title: String) {
                appScope.launch {
                    repository.recordHistory(url, title)
                }
            }

            override fun onTabPageStarted(tabId: String, url: String) {
                if (tabManager.activeTab?.id == tabId) dismissLinkContext()
                if (::pageTranslateController.isInitialized) {
                    pageTranslateController.onTabPageStarted(tabId, url)
                }
                if (::smartAutofillController.isInitialized) {
                    smartAutofillController.onTabPageStarted(tabId, url)
                }
                if (::pageSummaryController.isInitialized) {
                    pageSummaryController.onTabUrlChanged(tabId, url)
                }
                if (::aiUserscriptAgent.isInitialized) {
                    aiUserscriptAgent.onTabPageStarted(tabId, url)
                }
            }

            override fun onRequestDownload(
                incognito: Boolean,
                url: String,
                userAgent: String,
                contentDisposition: String,
                mimeType: String,
                contentLength: Long,
                cookies: String,
                referer: String,
            ) {
                val suggested = if (contentDisposition.isNotBlank()) {
                    runCatching { URLUtil.guessFileName(url, contentDisposition, mimeType) }
                        .getOrNull()
                        ?.takeIf { it.isNotBlank() && it != "downloadfile.bin" && it != "download.bin" }
                } else {
                    null
                }
                notifications.requestPermission?.invoke()
                downloadCoordinator.enqueueDownload(
                    incognito = incognito,
                    url = url,
                    suggestedFilename = suggested,
                    cookies = cookies,
                    userAgent = userAgent,
                    referer = referer,
                    mimeTypeHint = mimeType,
                )
                showToast(getString(R.string.toast_download_started))
            }

            override fun onUserscriptInstallUrlDetected(url: String) {
                _pendingUserscriptInstallUrl.value = url
            }

            override fun onLinkLongPressed(target: WebLinkContextTarget) {
                _pendingLinkContext.value = target
            }

            override fun onJsDialogRequest(request: WebJsDialogRequest) {
                _pendingJsDialog.value = request
            }

            override fun onFileChooserRequest(
                callback: ValueCallback<Array<Uri>>?,
                params: WebChromeClient.FileChooserParams?,
            ) {
                val handler = fileChooserHandler
                if (handler != null) {
                    handler(callback, params)
                } else {
                    callback?.onReceiveValue(null)
                }
            }

            override fun onShowCustomFullscreenView(
                view: View,
                callback: WebChromeClient.CustomViewCallback,
            ) {
                customViewCallback = callback
                _fullscreenVideoView.value = view
            }

            override fun onHideCustomFullscreenView() {
                customViewCallback = null
                _fullscreenVideoView.value = null
            }

            override fun onBlockedAppLink(url: String) {
                val scheme = url.substringBefore(':', "")
                showToast(
                    if (scheme.isNotBlank()) getString(R.string.toast_applink_blocked_scheme, scheme)
                    else getString(R.string.toast_applink_blocked),
                )
            }

        }

        val webNotifications = com.github.gbandszxc.yuuka.browser.WebNotifications(this)
        val webViewUserscriptBridge = object : UserscriptWebViewBridge {
            override fun attachToWebView(tabId: String, webView: WebView) {
                webNotifications.configure(tabId, webView)
                userscriptRuntimeBridge.attachToWebView(tabId, webView)
            }

            override fun detachFromWebView(tabId: String, webView: WebView) {
                webNotifications.detach(webView)
                userscriptRuntimeBridge.detachWebView(tabId, webView)
            }

            override fun onDocumentEnd(tabId: String, webView: WebView, url: String) {
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                    userscriptRuntimeBridge.refreshScriptsForWebView(tabId, webView)
                }
            }
        }

        tabManager = BrowserTabManager(
            context = this,
            callbacks = tabCallbacks,
            pluginHost = pluginHost,
            userscriptBridge = webViewUserscriptBridge,
            initialAccountId = AccountIds.DEFAULT,
        )
        val matchedUserscriptNamesProvider: (String) -> List<String> = { url ->
            val locale = AppLocale.userscriptLocaleTag(AppLocale.activeLocale(this@YuukaApp))
            enabledUserscriptsCache
                .filter { UserscriptUrlMatcher.matches(it.metadata, url) }
                .map { it.metadata.displayName(locale) }
        }
        val pageBridgeFactory: (String) -> WebPageBridge = { tabId ->
            browserTabPageBridge(tabId, tabManager, pluginHost, matchedUserscriptNamesProvider)
        }
        sessionImageStore = SessionImageStore(File(cacheDir, "ai_session_images")).apply {
            clearAll()
        }
        devToolsAgentController = DevToolsAgentController(
            scope = appScope,
            aiConfigs = repository.aiConfigs,
            llmClient = aiLlmClient,
            bridgeFactory = pageBridgeFactory,
            imageStore = sessionImageStore,
        )
        pageTranslateController = PageTranslateController(
            scope = appScope,
            aiConfigs = repository.aiConfigs,
            llmClient = aiLlmClient,
            repository = repository,
            tabManager = tabManager,
        )
        pageSummaryController = PageSummaryController(
            scope = appScope,
            aiConfigs = repository.aiConfigs,
            llmClient = aiLlmClient,
            tabManager = tabManager,
            languageTagProvider = { AppLocale.activeLocale(this@YuukaApp).toLanguageTag() },
        )
        smartAutofillController = SmartAutofillController(
            scope = appScope,
            aiConfigs = repository.aiConfigs,
            profileVault = repository.profileVault,
            llmClient = aiLlmClient,
            tabManager = tabManager,
        )
        aiUserscriptAgent = AiUserscriptAgent(
            scope = appScope,
            aiConfigs = repository.aiConfigs,
            llmClient = aiLlmClient,
            imageStore = sessionImageStore,
            bridgeFactory = pageBridgeFactory,
            repository = repository,
            userscriptInstaller = userscriptInstaller,
        )
        appScope.launch(Dispatchers.Main) {
            repository.notificationAccess.collect {
                notifications.clearSources(it)
                tabManager.forEachLiveWebView(webNotifications::configure)
            }
        }
        repository.backups.readTabs = { id ->
            withContext(Dispatchers.Main.immediate) { tabManager.sessionForBackup(id) }
        }
        repository.backups.restoreTabs = { id, tabs ->
            val restored = withContext(Dispatchers.Default) { tabs.map { it.restoreTab() } }
            withContext(Dispatchers.Main.immediate) {
                tabManager.restoreSession(id, restored, tabs.firstOrNull { it.selected }?.id)
            }
        }

        appScope.launch {
            repository.awaitInitialized()
            repository.profileVault.states.collect { }
        }
        appScope.launch {
            repository.awaitInitialized()
            repository.passwords.states.collect { state ->
                withContext(Dispatchers.Main) {
                    if (state.account == repository.activeAccountId.value) {
                        if (state.account != tabManager.activeAccountId) openBrowser()
                        tabManager.updatePasswords(state)
                    }
                }
            }
        }
        appScope.launch {
            repository.observePluginStates().collect { savedEntities ->
                pluginHost.restoreStates(
                    savedEntities.map {
                        PluginSavedState(
                            id = it.pluginId,
                            enabled = it.enabled,
                            configJson = it.configJson,
                        )
                    },
                )
            }
        }

        appScope.launch {
            repository.settings.collect { settings ->
                val isSystemDark =
                    (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                        Configuration.UI_MODE_NIGHT_YES
                val darkEnabled = when (settings.themeMode) {
                    ThemeMode.Dark -> true
                    ThemeMode.Light -> false
                    ThemeMode.System -> isSystemDark
                }
                val searchTemplate = settings.searchEngine.resolveTemplate(settings.customSearchUrl)
                mainHandler.post {
                    tabManager.setDarkMode(darkEnabled)
                    tabManager.applyRuntimeSettings(
                        sites = settings.sites,
                        javaScriptEnabled = settings.javaScriptEnabled,
                        webPullToRefresh = settings.webPullToRefresh,
                        acceptCookies = settings.acceptCookies,
                        blockThirdPartyCookies = settings.blockThirdPartyCookies,
                        textZoomPercent = settings.textZoomPercent,
                        defaultDesktopUa = settings.defaultUaMode == UserAgentMode.Desktop,
                        customUa = if (settings.defaultUaMode == UserAgentMode.Custom) settings.customUa else "",
                        searchEngineUrlTemplate = searchTemplate,
                    )
                }
            }
        }

        appScope.launch {
            repository.observeUserscriptSummaries()
                .distinctUntilChanged()
                .flowOn(Dispatchers.Default)
                .collect { scripts ->
                    val locale = AppLocale.userscriptLocaleTag(AppLocale.activeLocale(this@YuukaApp))
                    val enabledScripts = scripts.filter { it.enabled }.map { it.toSummary() }
                    enabledUserscriptsCache = enabledScripts
                    val names = enabledScripts.associate { it.id to it.metadata.displayName(locale) }
                    val targets = mutableListOf<Pair<String, WebView>>()
                    withContext(Dispatchers.Main.immediate) {
                        notifications.scriptNames = names
                        tabManager.forEachLiveWebView { tabId, webView -> targets.add(tabId to webView) }
                    }
                    userscriptRuntimeBridge.refreshAllWebViews(targets)
                }
        }

        appScope.launch {
            repository.awaitInitialized()
            var lastAccountId = repository.activeAccountId.value
            repository.activeAccountId.collect { nextId ->
                if (nextId != lastAccountId) {
                    lastAccountId = nextId
                    devToolsAgentController.clearAll()
                    pageTranslateController.clearAll()
                    pageSummaryController.clearAll()
                    smartAutofillController.clearAll()
                    aiUserscriptAgent.clearAll()
                    sessionImageStore.clearAll()
                    mainHandler.post {
                        notifications.clearDownloads()
                        notifications.clearSources()
                    }
                    withContext(Dispatchers.Main.immediate) {
                        openBrowser()
                        tabManager.forEachLiveWebView { tabId, webView ->
                            userscriptRuntimeBridge.refreshScriptsForWebView(tabId, webView)
                        }
                    }
                    downloadCoordinator.reloadFromPersistence()
                }
            }
        }

        appScope.launch(Dispatchers.Main) {
            val startupMode = repository.settings.map { it.startupMode }.distinctUntilChanged()
            @OptIn(kotlinx.coroutines.FlowPreview::class)
            combine(
                tabManager.tabs.map { list ->
                    list.filterNot { it.isIncognito }.map { tab ->
                        listOf(tab.id, tab.history, tab.group.name, tab.isDesktopUa, tab.openerTabId)
                    }
                }.distinctUntilChanged(),
                tabManager.activeTabId,
                startupMode,
            ) { _, _, mode ->
                if (tabManager.tabs.value.isEmpty() || mode != StartupMode.Restore) null
                else tabManager.activeAccountId
            }.debounce(500L).collect { account ->
                if (account != null) saveSession(account, tabManager.regularSession())
            }
        }
        appScope.launch {
            tabManager.tabs.collect { tabList ->
                val currentIds = tabList.map { it.id }.toSet()
                val removedIds = previousTabIds - currentIds
                val currentUrls = tabList.associate { it.id to it.url }
                previousTabIds = currentIds
                tabList.forEach { tab ->
                    val prevUrl = previousTabUrls[tab.id]
                    if (prevUrl != null && prevUrl != tab.url) {
                        pageTranslateController.onTabUrlChanged(tab.id, tab.url)
                        pageSummaryController.onTabUrlChanged(tab.id, tab.url)
                        smartAutofillController.onTabUrlChanged(tab.id, tab.url)
                    }
                }
                previousTabUrls = currentUrls
                if (removedIds.isNotEmpty()) {
                    devToolsAgentController.removeTabs(removedIds)
                    pageTranslateController.removeTabs(removedIds)
                    pageSummaryController.removeTabs(removedIds)
                    smartAutofillController.removeTabs(removedIds)
                    aiUserscriptAgent.removeTabs(removedIds)
                    removedIds.forEach { removedId ->
                        userscriptRuntimeBridge.clearMenuCommands(removedId)
                    }
                }
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::tabManager.isInitialized) tabManager.trimMemory(level)
        if (::pageSummaryController.isInitialized && ::tabManager.isInitialized) {
            pageSummaryController.trimMemory(tabManager.activeTabId.value)
        }
        com.github.gbandszxc.yuuka.ui.browser.BitmapCaches.trimMemory(level)
        if (::pluginHost.isInitialized) pluginHost.trimMemory()
    }

    override fun onLowMemory() {
        super.onLowMemory()
        onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
    }

    fun clearBrowsingData(selection: ClearDataSelection) {
        tabManager.clearWebViewData(selection)
        val accountId = repository.activeAccountId.value
        appScope.launch {
            if (selection.clearHistory) repository.clearHistory()
            if (selection.clearDownloadRecords) clearDownloadHistory(accountId)
            if (selection.clearAiCache) clearAiCaches()
        }
    }

    suspend fun clearAiCaches() {
        repository.clearTranslationCache()
        pageTranslateController.clearAllAndDom()
        pageSummaryController.clearAll()
        smartAutofillController.clearAll()
        aiUserscriptAgent.clearAll()
    }

    fun clearSiteData(view: WebView, page: HttpUrl, selection: ClearDataSelection) {
        val tab = tabManager.activeTab
        if (tab == null || activeWebView.value !== view || view.url?.toHttpUrlOrNull() != page ||
            tab.url.toHttpUrlOrNull() != page || tab.isIncognito && (selection.clearHistory || selection.clearDownloadRecords)
        ) {
            showToast(getString(R.string.toast_site_changed))
            return
        }
        val accountId = repository.activeAccountId.value
        appScope.launch(Dispatchers.Main.immediate) {
            try {
                if (selection.clearCache || selection.clearSiteStorage || selection.clearCookies) {
                    tabManager.clearImagePreviews(view)
                }
                val cleared = view.clearSiteData(page, selection)
                if (selection.clearHistory || selection.clearDownloadRecords) {
                    val removed = repository.clearSiteRecords(accountId, page.host, selection)
                    if (removed.isNotEmpty() && accountId == repository.activeAccountId.value) {
                        downloadCoordinator.forgetFinishedRecords(removed)
                        notifications.clearDownloads()
                    }
                }
                if (selection.clearCookies && !selection.clearHistory &&
                    activeWebView.value === view && view.url?.toHttpUrlOrNull() == page
                ) view.reload()
                showToast(
                    if (cleared) getString(R.string.toast_site_data_cleared)
                    else getString(R.string.toast_site_data_partial),
                )
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                showToast(getString(R.string.toast_site_data_failed))
            }
        }
    }

    suspend fun openBrowser(launchUrl: String? = null) = browserMutex.withLock {
        repository.awaitInitialized()
        val account = repository.activeAccountId.value
        if (tabManager.activeAccountId == account && tabManager.tabs.value.isNotEmpty()) {
            if (launchUrl != null) tabManager.createTab(url = launchUrl)
            return@withLock
        }
        val settings = repository.getCurrentSettings(account)
        val saved = repository.loadSession(account, settings.startupMode)
        val tabs = withContext(Dispatchers.Default) { saved.map { it.restoreTab() } }
        if (repository.activeAccountId.value != account) return@withLock
        tabManager.switchAccount(account)
        val startUrl = settings.homeUrl.takeIf { settings.startupMode == StartupMode.Homepage }
        tabManager.startSession(tabs, saved.firstOrNull { it.selected }?.id, startUrl, launchUrl)
    }

    private suspend fun saveSession(account: String, tabs: List<SessionTabEntity>) {
        try {
            repository.saveSession(account, tabs)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            showToast(getString(R.string.tabs_save_failed))
        }
    }

    private suspend fun flushSession() {
        if (tabManager.tabs.value.isNotEmpty()) saveSession(tabManager.activeAccountId, tabManager.regularSession())
    }

    fun saveSessionAsync() {
        if (!::tabManager.isInitialized || tabManager.tabs.value.isEmpty()) return
        val account = tabManager.activeAccountId
        appScope.launch {
            if (repository.settings.value.startupMode != StartupMode.Restore) return@launch
            val snapshot = withContext(Dispatchers.Main.immediate) {
                if (tabManager.activeAccountId != account || tabManager.tabs.value.isEmpty()) null
                else tabManager.regularSession()
            } ?: return@launch
            saveSession(account, snapshot)
        }
    }

    suspend fun clearDownloadHistory(account: String) {
        downloadCoordinator.forgetFinishedRecords(repository.clearDownloads(account))
        if (repository.activeAccountId.value == account) notifications.clearDownloads()
    }

    suspend fun prepareExit() {
        val cancellations = downloadCoordinator.downloads.value.filter { it.isUnfinished }
            .mapNotNull {
                if (it.incognito) downloadCoordinator.cancelDownload(it.id)
                else downloadCoordinator.pauseDownload(it.id)
            }
        withTimeoutOrNull(1000) { cancellations.joinAll() }
        withTimeoutOrNull(2000) { appScope.coroutineContext[Job]?.cancelAndJoin() }
        flushSession()
        withTimeoutOrNull(2000) { runCatching { ScriptUpdateWorker.schedule(this@YuukaApp, 0).await() } }
    }

    fun showToast(message: String, undo: (() -> Unit)? = null) {
        if (message.isBlank()) return
        toastJob?.cancel()
        val notice = AppNotice(message, undo)
        _toastMessage.value = notice
        toastJob = appScope.launch {
            delay(if (undo == null) 2600L else 6000L)
            if (_toastMessage.value === notice) {
                _toastMessage.value = null
            }
        }
    }

    fun undoNotice(notice: AppNotice) {
        if (_toastMessage.compareAndSet(notice, null)) notice.undo?.invoke()
    }

    fun dismissLinkContext() {
        _pendingLinkContext.value = null
    }

    fun dismissJsDialog() {
        _pendingJsDialog.value = null
    }

    fun exitFullscreenVideo() {
        val callback = customViewCallback
        customViewCallback = null
        _fullscreenVideoView.value = null
        runCatching { callback?.onCustomViewHidden() }
    }

    fun requestUserscriptInstall(url: String) {
        _pendingUserscriptInstallUrl.value = url
    }

    fun dismissUserscriptInstall() {
        _pendingUserscriptInstallUrl.value = null
    }

    fun setPluginEnabled(pluginId: String, enabled: Boolean) {
        pluginHost.setEnabled(pluginId, enabled)
        appScope.launch {
            repository.setPluginEnabled(pluginId, enabled)
        }
    }

    fun updatePluginConfig(pluginId: String, configJson: String) {
        pluginHost.updateConfig(pluginId, configJson)
        appScope.launch {
            repository.updatePluginConfig(pluginId, configJson)
        }
    }

    fun bindFileChooserHandler(
        handler: ((ValueCallback<Array<Uri>>?, WebChromeClient.FileChooserParams?) -> Unit)?,
    ) {
        fileChooserHandler = handler
    }

    suspend fun switchAccount(accountId: String) {
        val currentId = repository.activeAccountId.value
        if (currentId == accountId) return
        flushSession()
        if (!repository.switchAccount(accountId)) return
        val account = repository.getActiveAccount()
        showToast(getString(R.string.toast_account_switched, account.nickname))
    }

    suspend fun createAndSwitchAccount(
        nickname: String,
        bio: String = "",
        avatarBytes: ByteArray? = null,
    ): UserAccount {
        val created = repository.createAccount(nickname = nickname, bio = bio, avatarBytes = avatarBytes)
        flushSession()
        repository.switchAccount(created.id)
        showToast(getString(R.string.toast_account_created, created.nickname))
        return created
    }

    suspend fun deleteAccount(accountId: String): Boolean {
        if (accountId == AccountIds.DEFAULT) return false
        val wasActive = repository.activeAccountId.value == accountId
        if (wasActive) {
            repository.switchAccount(AccountIds.DEFAULT)
        }
        withContext(Dispatchers.Main.immediate) {
            if (wasActive) {
                openBrowser()
            }
            tabManager.deleteAccountProfile(accountId)
        }
        val deleted = repository.deleteAccount(accountId)
        if (deleted) {
            downloadCoordinator.reloadFromPersistence()
            showToast(getString(R.string.toast_account_deleted))
        }
        return deleted
    }
}

internal fun com.github.gbandszxc.yuuka.data.db.UserscriptSummaryRow.toSummary(): UserscriptSummary {
    val reparsed = UserscriptMetadataParser.parse(headerSnippet)
    return UserscriptSummary(
        metadata = UserscriptMetadata(
            id = id,
            name = name,
            localizedNames = reparsed?.localizedNames.orEmpty(),
            namespace = namespace,
            version = version,
            description = description,
            author = author,
            iconUrl = iconUrl,
            homepageUrl = homepageUrl,
            supportUrl = supportUrl,
            updateUrl = updateUrl,
            downloadUrl = downloadUrl,
            matches = parseJsonArrayStrings(matchesJson),
            includes = parseJsonArrayStrings(includesJson),
            excludes = parseJsonArrayStrings(excludesJson),
            excludeMatches = parseJsonArrayStrings(excludeMatchesJson),
            grants = parseJsonArrayStrings(grantsJson),
            connects = parseJsonArrayStrings(connectsJson),
            requires = parseJsonArrayStrings(requiresJson),
            resources = parseUserscriptResources(resourcesJson),
            runAt = UserscriptRunAt.fromWire(runAt),
            noFrames = noFrames,
            metaHeaderText = reparsed?.metaHeaderText.orEmpty(),
        ),
        enabled = enabled,
        installedAt = installedAt,
        updatedAt = updatedAt,
    )
}

internal fun UserscriptEntity.toInstalledUserscript(): InstalledUserscript {
    val reparsed = UserscriptMetadataParser.parse(sourceCode)
    return InstalledUserscript(
        id = id,
        metadata = UserscriptMetadata(
            id = id,
            name = name,
            localizedNames = reparsed?.localizedNames.orEmpty(),
            namespace = namespace,
            version = version,
            description = description,
            author = author,
            iconUrl = iconUrl,
            homepageUrl = homepageUrl,
            supportUrl = supportUrl,
            updateUrl = updateUrl,
            downloadUrl = downloadUrl,
            matches = parseJsonArrayStrings(matchesJson),
            includes = parseJsonArrayStrings(includesJson),
            excludes = parseJsonArrayStrings(excludesJson),
            excludeMatches = parseJsonArrayStrings(excludeMatchesJson),
            grants = parseJsonArrayStrings(grantsJson),
            connects = parseJsonArrayStrings(connectsJson),
            requires = parseJsonArrayStrings(requiresJson),
            resources = parseUserscriptResources(resourcesJson),
            runAt = UserscriptRunAt.fromWire(runAt),
            noFrames = noFrames,
            metaHeaderText = reparsed?.metaHeaderText.orEmpty(),
        ),
        sourceCode = sourceCode,
        enabled = enabled,
        installedAt = installedAt,
        updatedAt = updatedAt,
    )
}

internal fun InstalledUserscript.toEntity(): UserscriptEntity {
    val resObj = JSONObject()
    metadata.resources.forEach { spec ->
        resObj.put(spec.name, spec.url)
    }
    return UserscriptEntity(
        id = id,
        name = metadata.name,
        namespace = metadata.namespace,
        version = metadata.version,
        description = metadata.description,
        author = metadata.author,
        iconUrl = metadata.iconUrl,
        homepageUrl = metadata.homepageUrl,
        supportUrl = metadata.supportUrl,
        updateUrl = metadata.updateUrl,
        downloadUrl = metadata.downloadUrl,
        matchesJson = JSONArray(metadata.matches).toString(),
        includesJson = JSONArray(metadata.includes).toString(),
        excludesJson = JSONArray(metadata.excludes).toString(),
        excludeMatchesJson = JSONArray(metadata.excludeMatches).toString(),
        grantsJson = JSONArray(metadata.grants).toString(),
        connectsJson = JSONArray(metadata.connects).toString(),
        requiresJson = JSONArray(metadata.requires).toString(),
        resourcesJson = resObj.toString(),
        runAt = metadata.runAt.wire,
        noFrames = metadata.noFrames,
        sourceCode = sourceCode,
        enabled = enabled,
        installedAt = installedAt,
        updatedAt = updatedAt,
    )
}

private fun DownloadRecord.toEntity(): DownloadEntity = DownloadEntity(
    id = id,
    fileName = filename,
    url = url,
    mimeType = mimeType,
    totalBytes = totalBytes,
    downloadedBytes = downloadedBytes,
    status = status.name,
    contentUri = contentUri,
    errorMessage = errorMessage,
    createdAt = createdAtMs,
    encryptedResumeData = if (isUnfinished) encryptResumeData() else null,
)

private fun DownloadRecord.encryptResumeData(): String = SecretCrypto.downloads.encrypt(
    JSONObject().apply {
        put("id", id)
        put("account", accountId)
        put("url", url)
        put("headers", headersJson)
        put("cookies", cookies)
        put("userAgent", userAgent)
        put("referer", referer)
        ranges?.let {
            put("target", it.url)
            put("validator", it.validator)
            put("written", JSONArray(it.written))
        }
    }.toString(),
)

private fun DownloadEntity.toRecord(account: String): DownloadRecord {
    val data = encryptedResumeData?.let { encrypted ->
        runCatching { JSONObject(SecretCrypto.downloads.decrypt(encrypted)) }.getOrNull()
            ?.takeIf { it.optString("id") == id && it.optString("account") == account && it.optString("url") == url }
    }
    val ranges = data?.optJSONArray("written")?.let { written ->
        runCatching {
            DownloadRanges(data.getString("target"), data.getString("validator"), totalBytes,
                List(written.length()) { written.getLong(it) })
        }.getOrNull()
    }
    return DownloadRecord(
        accountId = account,
        id = id,
        url = url,
        filename = fileName,
        mimeType = mimeType,
        totalBytes = totalBytes,
        downloadedBytes = ranges?.downloaded ?: downloadedBytes,
        status = DownloadStatus.entries.firstOrNull { it.name == status } ?: DownloadStatus.Failed,
        contentUri = contentUri,
        errorMessage = errorMessage,
        createdAtMs = createdAt,
        updatedAtMs = createdAt,
        userAgent = data?.optString("userAgent").orEmpty(),
        cookies = data?.optString("cookies").orEmpty(),
        referer = data?.optString("referer").orEmpty(),
        headersJson = data?.optString("headers", "{}") ?: "{}",
        ranges = ranges,
    )
}

private fun parseJsonArrayStrings(raw: String): List<String> = runCatching {
    val arr = JSONArray(raw)
    List(arr.length()) { index -> arr.optString(index) }.filter { it.isNotEmpty() }
}.getOrDefault(emptyList())

private fun parseUserscriptResources(raw: String): List<UserscriptResourceSpec> = runCatching {
    val obj = JSONObject(raw)
    buildList {
        val keys = obj.keys()
        while (keys.hasNext()) {
            val name = keys.next()
            val url = obj.optString(name)
            if (name.isNotBlank() && url.isNotBlank()) {
                add(UserscriptResourceSpec(name = name, url = url))
            }
        }
    }
}.getOrDefault(emptyList())
