package com.github.gbandszxc.yuuka.browser

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.view.PixelCopy
import android.net.Uri
import com.github.gbandszxc.yuuka.data.net.SharedHttp
import com.github.gbandszxc.yuuka.data.net.SharedHttp.readBodyBytesCapped
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.util.concurrent.TimeUnit
import com.github.gbandszxc.yuuka.ai.userscript.UserscriptCodeExtractor
import com.github.gbandszxc.yuuka.ai.userscript.UserscriptPreviewJs
import com.github.gbandszxc.yuuka.userscript.UserscriptMetadata
import com.github.gbandszxc.yuuka.userscript.greasyForkPageRegex
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.MotionEvent
import android.view.View
import android.view.ViewStructure
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ProfileStore
import androidx.webkit.ScriptHandler
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.github.gbandszxc.yuuka.data.db.AccountIds
import com.github.gbandszxc.yuuka.data.db.SessionTabEntity
import com.github.gbandszxc.yuuka.data.repository.PasswordState
import com.github.gbandszxc.yuuka.plugin.ConsoleLogEntry
import com.github.gbandszxc.yuuka.plugin.DevToolsNetworkCandidate
import com.github.gbandszxc.yuuka.plugin.ExternalSchemeDecision
import com.github.gbandszxc.yuuka.data.repository.ClearDataSelection
import com.github.gbandszxc.yuuka.data.repository.SearchEngine
import com.github.gbandszxc.yuuka.data.repository.SiteSettings
import com.github.gbandszxc.yuuka.data.repository.siteHost
import com.github.gbandszxc.yuuka.plugin.PluginHost
import com.github.gbandszxc.yuuka.plugin.PluginIds
import com.github.gbandszxc.yuuka.plugin.ReaderArticle
import com.github.gbandszxc.yuuka.plugin.ReaderPlugin
import com.github.gbandszxc.yuuka.plugin.SniffedMediaCandidate
import org.json.JSONObject
import org.json.JSONTokener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import java.net.URLEncoder
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

private fun liveTabCapacity(context: Context): Int {
    val manager = context.getSystemService(ActivityManager::class.java) ?: return 3
    val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
    return TabMemoryPolicy.capacityFor(memory.advertisedMem, manager.isLowRamDevice)
}

class BrowserTabManager(
    private val context: Context,
    private val callbacks: BrowserTabHostCallbacks,
    private val pluginHost: PluginHost,
    private val userscriptBridge: UserscriptWebViewBridge? = null,
    maxLiveWebViews: Int = liveTabCapacity(context),
    initialAccountId: String = AccountIds.DEFAULT,
) {
    private data class SavedWebViewState(
        val bundle: Bundle,
        val mirror: WebHistoryMirrorSnapshot,
        val readingPosition: ReadingPosition?,
    )

    private data class ReadingPosition(val url: String, val x: Int, val y: Int)

    private data class PooledWebView(
        val tabId: String,
        val webView: WebView,
        val isIncognito: Boolean,
        val imagePreviews: PageImagePreviews,
        val mirror: WebHistoryMirror = WebHistoryMirror(),
        val scriptHandlers: MutableList<ScriptHandler> = mutableListOf(),
        var pendingPosition: ReadingPosition? = null,
        var pendingOverviewReset: Boolean = false,
    ) {
        fun saveState(): SavedWebViewState? {
            if (isIncognito) return null
            val bundle = Bundle().takeIf { webView.saveState(it) != null } ?: return null
            val position = webView.url?.takeIf { webView.scrollX != 0 || webView.scrollY != 0 }
                ?.let { ReadingPosition(it, webView.scrollX, webView.scrollY) }
            return SavedWebViewState(bundle, mirror.snapshot(), position)
        }
    }

    private data class ClosedTabEntry(
        val state: BrowserTabState,
        val index: Int,
        val savedState: SavedWebViewState?,
    )

    private data class AccountTabSession(
        val tabs: List<BrowserTabState>,
        val activeTabId: String?,
        val lastRegularId: String?,
        val savedBundles: HashMap<String, SavedWebViewState>,
        val closedTabs: List<ClosedTabEntry>,
    )

    private val thumbnailCache = object : android.util.LruCache<String, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }
    private val transitionFrames = android.util.LruCache<String, Bitmap>(3)
    private var captureSequence = 0L
    private val _thumbnailVersion = MutableStateFlow(0)
    val thumbnailVersion: StateFlow<Int> = _thumbnailVersion.asStateFlow()

    fun thumbnailFor(tabId: String): Bitmap? = thumbnailCache.get(tabId)

    fun transitionFrameFor(tabId: String): Bitmap? = transitionFrames.get(tabId) ?: thumbnailFor(tabId)

    private fun putThumbnail(tabId: String, bitmap: Bitmap) {
        thumbnailCache.put(tabId, bitmap)
        _thumbnailVersion.update { it + 1 }
    }

    private fun removeThumbnail(tabId: String) {
        transitionFrames.remove(tabId)
        if (thumbnailCache.remove(tabId) != null) _thumbnailVersion.update { it + 1 }
    }

    private fun evictThumbnails(ids: Set<String>) {
        var changed = false
        for (id in ids) {
            transitionFrames.remove(id)
            if (thumbnailCache.remove(id) != null) changed = true
        }
        if (changed) _thumbnailVersion.update { it + 1 }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _tabs = MutableStateFlow<List<BrowserTabState>>(emptyList())
    val tabs: StateFlow<List<BrowserTabState>> = _tabs.asStateFlow()

    private val _activeTabId = MutableStateFlow<String?>(null)
    val activeTabId: StateFlow<String?> = _activeTabId.asStateFlow()

    private val _sniffedMediaByTab = MutableStateFlow<Map<String, List<SniffedMediaItem>>>(emptyMap())
    val sniffedMediaByTab: StateFlow<Map<String, List<SniffedMediaItem>>> = _sniffedMediaByTab.asStateFlow()

    private val _devtoolsLogs = MutableStateFlow<List<ConsoleLogEntry>>(emptyList())
    val devtoolsLogs: StateFlow<List<ConsoleLogEntry>> = _devtoolsLogs.asStateFlow()

    private val _devtoolsNetworkByTab = MutableStateFlow<Map<String, List<DevToolsNetworkEntry>>>(emptyMap())
    val devtoolsNetworkByTab: StateFlow<Map<String, List<DevToolsNetworkEntry>>> = _devtoolsNetworkByTab.asStateFlow()

    private val pickedElementNonce = AtomicLong(0L)
    private val _pickedElement = MutableStateFlow<PickedElementEvent?>(null)
    val pickedElement: StateFlow<PickedElementEvent?> = _pickedElement.asStateFlow()

    private val pendingAiEvals = ConcurrentHashMap<String, CompletableDeferred<String>>()

    private val _canReopenClosedTab = MutableStateFlow(false)
    val canReopenClosedTab: StateFlow<Boolean> = _canReopenClosedTab.asStateFlow()

    val activeTab: BrowserTabState?
        get() {
            val id = _activeTabId.value ?: return null
            return _tabs.value.firstOrNull { it.id == id }
        }

    var searchEngineUrlTemplate: String = SearchEngine.Google.searchUrlTemplate

    @Volatile
    private var darkModeEnabled: Boolean = false

    private var jsEnabled: Boolean = true
    private var webPullToRefresh = true
    private var cookiesEnabled: Boolean = true
    private var blockThirdPartyCookies: Boolean = false
    private var textZoomPercent: Int = 100
    @Volatile private var sites: Map<String, SiteSettings> = emptyMap()
    private var defaultDesktopUa: Boolean = false
    private var customUserAgent: String = ""
    private var defaultMobileUserAgent: String? = null
    private var defaultMobileUserAgentMetadata: UserAgentMetadata? = null
    var activeAccountId: String = if (AccountIds.isValid(initialAccountId)) initialAccountId else AccountIds.DEFAULT
        private set
    private var lastRegularId: String? = null
    private val imagePreviewCache = ImagePreviewCache()
    private val memoryPolicy = TabMemoryPolicy(maxLiveWebViews)
    private var backgroundTrim: Job? = null
    private var surfaceTrim: Job? = null
    private val liveWebViews = LinkedHashMap<String, PooledWebView>()
    private val savedWebViewBundles = object : LinkedHashMap<String, SavedWebViewState>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SavedWebViewState>?): Boolean =
            size > MAX_SAVED_BUNDLES
    }
    private val closedTabStack = ArrayDeque<ClosedTabEntry>()
    private val accountSessions = HashMap<String, AccountTabSession>()

    val passwords = PasswordBridge { id, view ->
        activeTabId.value == id && liveWebViews[id]?.webView === view && view.isShown
    }

    fun updatePasswords(state: PasswordState) {
        if (state.account != activeAccountId || !passwords.update(state)) return
        liveWebViews.values.forEach {
            passwords.configure(it.webView, it.isIncognito)
            if (!it.isIncognito) syncDocumentStartScripts(it)
        }
    }

    init {
        pluginHost.onAdBlockedListener = { tabId ->
            updateTab(tabId) { tab -> tab.copy(blockedAdsCount = tab.blockedAdsCount + 1) }
        }
        pluginHost.onMediaSniffedListener = { candidate ->
            recordSniffedMedia(candidate)
        }
        pluginHost.onDevToolsRequestListener = { candidate ->
            recordDevToolsNetwork(
                DevToolsNetworkEntry(
                    id = UUID.randomUUID().toString(),
                    tabId = candidate.tabId,
                    method = candidate.method,
                    url = candidate.url,
                    resourceType = candidate.resourceType,
                ),
            )
        }
        scope.launch {
            var lastScripts = emptyList<Pair<String, String>>()
            pluginHost.states.collect {
                val nextScripts = pluginHost.collectDocumentStartScripts()
                if (nextScripts != lastScripts) {
                    lastScripts = nextScripts
                    liveWebViews.values.forEach { pooled ->
                        syncDocumentStartScripts(pooled)
                    }
                }
            }
        }
    }

    fun setDarkMode(enabled: Boolean) {
        if (darkModeEnabled == enabled) return
        darkModeEnabled = enabled
        if (liveWebViews.isNotEmpty() && WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            liveWebViews.values.forEach { pooled ->
                WebSettingsCompat.setAlgorithmicDarkeningAllowed(pooled.webView.settings, enabled)
            }
        }
    }

    fun applyRuntimeSettings(
        sites: Map<String, SiteSettings>,
        javaScriptEnabled: Boolean,
        webPullToRefresh: Boolean,
        acceptCookies: Boolean,
        blockThirdPartyCookies: Boolean,
        textZoomPercent: Int,
        defaultDesktopUa: Boolean,
        customUa: String,
        searchEngineUrlTemplate: String,
    ) {
        this.searchEngineUrlTemplate = searchEngineUrlTemplate
        val zoom = textZoomPercent.coerceIn(50, 200)
        val userAgent = customUa.trim()
        val gestureSettingsChanged = this.webPullToRefresh != webPullToRefresh || jsEnabled != javaScriptEnabled
        val defaultDesktopChanged = this.defaultDesktopUa != defaultDesktopUa
        if (!gestureSettingsChanged && !defaultDesktopChanged && this.sites == sites && cookiesEnabled == acceptCookies &&
            this.blockThirdPartyCookies == blockThirdPartyCookies && this.textZoomPercent == zoom &&
            customUserAgent == userAgent
        ) return

        this.webPullToRefresh = webPullToRefresh
        this.sites = sites
        this.jsEnabled = javaScriptEnabled
        this.cookiesEnabled = acceptCookies
        this.blockThirdPartyCookies = blockThirdPartyCookies
        this.textZoomPercent = zoom
        this.defaultDesktopUa = defaultDesktopUa
        this.customUserAgent = userAgent

        if (defaultDesktopChanged) {
            _tabs.update { list ->
                list.map { tab ->
                    if (tab.isHome && tab.history == TabHistory.Home && tab.isDesktopUa != defaultDesktopUa) {
                        tab.copy(isDesktopUa = defaultDesktopUa)
                    } else {
                        tab
                    }
                }
            }
        }

        if (liveWebViews.isNotEmpty()) {
            runCatching {
                val cm = activeCookieManager()
                cm.setAcceptCookie(acceptCookies)
            }
        }
        liveWebViews.forEach { (tabId, pooled) ->
            val tab = _tabs.value.firstOrNull { it.id == tabId }
            val isDesktop = tab?.isDesktopUa == true
            pooled.webView.settings.apply {
                this.javaScriptEnabled = javaScriptEnabled
                applyUserAgent(this, isDesktop)
            }
            if (gestureSettingsChanged || defaultDesktopChanged) {
                syncDocumentStartScripts(pooled)
                if (gestureSettingsChanged && javaScriptEnabled) {
                    pooled.webView.evaluateJavascript(pageGestures(), null)
                }
            }
            applySite(tabId, pooled.webView, pooled.webView.url.orEmpty())
        }
    }

    fun updatePrivateSite(tabId: String, host: String, change: (SiteSettings) -> SiteSettings) {
        val tab = activeTab?.takeIf { it.id == tabId && it.isIncognito && siteHost(it.url) == host } ?: return
        val updated = change(tab.privateSites[host] ?: SiteSettings())
        updateTab(tabId) { it.copy(privateSites = it.privateSites + (host to updated)) }
        liveWebViews[tabId]?.let { applySite(tabId, it.webView, tab.url) }
    }

    private fun applySite(tabId: String, view: WebView, url: String) {
        val tab = _tabs.value.firstOrNull { it.id == tabId } ?: return
        val rule = (if (tab.isIncognito) tab.privateSites else sites)[siteHost(url)]
        view.settings.textZoom = rule?.textZoom ?: textZoomPercent
        view.settings.blockNetworkImage = rule?.blockImages == true
        activeCookieManager(tab.isIncognito).setAcceptThirdPartyCookies(
            view, cookiesEnabled && !(rule?.blockThirdParty ?: blockThirdPartyCookies),
        )
    }

    fun clearImagePreviews(view: WebView) {
        liveWebViews.values.firstOrNull { it.webView === view }?.imagePreviews?.clear()
    }

    fun clearWebViewData(selection: ClearDataSelection) {
        if (selection.clearCache || selection.clearSiteStorage || selection.clearCookies) {
            clearPageFrames()
        }
        runCatching {
            liveWebViews.values.forEach { pooled ->
                if (selection.clearCache || selection.clearSiteStorage || selection.clearCookies) pooled.imagePreviews.clear()
                if (selection.clearCache) {
                    pooled.webView.clearCache(true)
                }
                if (selection.clearFormData) {
                    pooled.webView.clearFormData()
                }
                if (selection.clearHistory) {
                    pooled.webView.clearHistory()
                }
            }
            if (selection.clearSiteStorage) {
                activeWebStorage().deleteAllData()
            }
            if (selection.clearCookies) {
                val cm = activeCookieManager()
                cm.removeAllCookies(null)
                cm.flush()
            }
        }
        if (selection.clearHistory) {
            savedWebViewBundles.clear()
            _tabs.update { current ->
                current.map { it.copy(history = it.history.clearHistory()) }
            }
            val tabsById = _tabs.value.associateBy { it.id }
            liveWebViews.forEach { (tabId, pooled) ->
                tabsById[tabId]?.let { tab ->
                    pooled.mirror.onHistoryCleared(tab.history, pooled.webView.historySnapshot())
                }
            }
        }
    }

    fun forEachLiveWebView(action: (tabId: String, webView: WebView) -> Unit) {
        liveWebViews.forEach { (tabId, pooled) -> action(tabId, pooled.webView) }
    }

    fun captureActiveThumbnail() {
        val id = _activeTabId.value ?: return
        val wv = liveWebViews[id]?.webView ?: return
        captureThumbnail(id, wv)
    }

    fun createTab(
        url: String? = null,
        isIncognito: Boolean = false,
        switchTo: Boolean = true,
        groupName: String = activeTab?.group?.takeIf { it.isIncognito == isIncognito }?.name.orEmpty(),
        isDesktopUa: Boolean = defaultDesktopUa,
    ): String {
        val tabId = UUID.randomUUID().toString()
        val resolvedUrl = url?.trim()?.takeIf { it.isNotEmpty() }?.let {
            resolveInputToUrl(it, searchEngineUrlTemplate)
        }
        if (resolvedUrl != null && isUserscriptInstallUrl(resolvedUrl)) {
            callbacks.onUserscriptInstallUrlDetected(resolvedUrl)
            if (_tabs.value.isNotEmpty()) {
                return _activeTabId.value ?: _tabs.value.first().id
            }
        }
        val effectiveUrl = resolvedUrl?.takeUnless { isUserscriptInstallUrl(it) }
        val history = if (effectiveUrl == null) {
            TabHistory.Home
        } else {
            TabHistory.of(effectiveUrl, "", isHome = false)
        }
        val newTab = BrowserTabState(
            id = tabId,
            url = history.url,
            title = "",
            isHome = history.isHome,
            group = TabGroup(isIncognito, groupName.trim()),
            isLoading = !history.isHome,
            history = history,
            isDesktopUa = isDesktopUa,
        )
        _tabs.update { it + newTab }
        if (switchTo || _activeTabId.value == null) {
            selectTab(tabId)
        } else if (!history.isHome) {
            getOrCreatePooledWebView(tabId, isIncognito).webView.onPause()
        }
        return tabId
    }

    fun reorderGroupTabs(group: TabGroup, orderedTabIds: List<String>) {
        _tabs.update { it.reorderGroup(group, orderedTabIds) }
    }

    fun moveTab(tabId: String, target: TabGroup): TabLayoutSnapshot? {
        var snapshot: TabLayoutSnapshot? = null
        _tabs.update { current ->
            val next = current.moveTabsToGroup(listOf(tabId), target)
            if (next === current) current else {
                snapshot = TabLayoutSnapshot(current.map { it.id to it.group })
                next
            }
        }
        return snapshot
    }

    fun groupTabs(tabIds: List<String>, target: TabGroup): TabLayoutSnapshot? {
        if (target.name.isBlank() || tabIds.isEmpty()) return null
        var snapshot: TabLayoutSnapshot? = null
        _tabs.update { current ->
            val next = current.moveTabsToGroup(tabIds, target)
            if (next === current) current else {
                snapshot = TabLayoutSnapshot(current.map { it.id to it.group })
                next
            }
        }
        return snapshot
    }

    fun restoreTabLayout(snapshot: TabLayoutSnapshot) {
        _tabs.update { it.restoreLayout(snapshot) }
    }

    fun renameGroup(group: TabGroup, name: String) {
        val target = group.copy(name = name.trim())
        if (group.name.isEmpty() || target == group) return
        if (target.name.isNotEmpty() && _tabs.value.any { it.group == target }) return
        fun rename(tab: BrowserTabState) = if (tab.group == group) tab.copy(group = target) else tab
        _tabs.update { it.map(::rename) }
        closedTabStack.indices.forEach { index ->
            val entry = closedTabStack[index]
            if (entry.state.group == group) closedTabStack[index] = entry.copy(state = rename(entry.state))
        }
    }

    fun selectTab(tabId: String) {
        val targetTab = _tabs.value.firstOrNull { it.id == tabId } ?: return
        val previousId = _activeTabId.value
        if (previousId == tabId && ((targetTab.isHome && !targetTab.isPendingWindow) || liveWebViews.containsKey(tabId))) {
            return
        }
        if (previousId != null && previousId != tabId) {
            liveWebViews[previousId]?.let { oldPooled ->
                oldPooled.webView.onPause()
                callbacks.onDetachWebViewFromTab(previousId, oldPooled.webView)
            }
        }
        passwords.dismiss()
        if (!targetTab.isIncognito) lastRegularId = tabId
        _activeTabId.value = tabId
        if (targetTab.isHome && !targetTab.isPendingWindow) {
            rebalanceTabs()
            return
        }
        val resident = liveWebViews.remove(tabId)
        val pooled = if (resident != null) {
            liveWebViews[tabId] = resident
            rebalanceTabs()
            resident
        } else {
            getOrCreatePooledWebView(tabId, targetTab.isIncognito, autoLoadCurrent = false)
        }
        val webView = pooled.webView
        webView.onResume()
        callbacks.onAttachWebViewToTab(tabId, webView)
        if (resident == null && !targetTab.isPendingWindow && !pooled.mirror.hasPendingNavigation) {
            executeWebNavigation(tabId, targetTab, targetTab.history, pooled, fromHome = true)
        }
    }

    fun submitAddress(input: String) {
        val url = resolveInputToUrl(input, searchEngineUrlTemplate)
        if (greasyForkPageRegex.matches(url) || isUserscriptInstallUrl(url)) {
            callbacks.onUserscriptInstallUrlDetected(url)
        } else {
            openUrlInActiveOrNewTab(url)
        }
    }

    fun navigate(tabId: String, rawInput: String) {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return
        val tab = _tabs.value.firstOrNull { it.id == tabId } ?: return
        val targetUrl = resolveInputToUrl(trimmed, searchEngineUrlTemplate)
        if (isUserscriptInstallUrl(targetUrl)) {
            callbacks.onUserscriptInstallUrlDetected(targetUrl)
            return
        }
        val oldIndex = tab.history.currentIndex
        val (nextHistory, dropped) = if (tab.isPendingWindow) {
            TabHistory.of(targetUrl, "", isHome = false) to 0
        } else {
            tab.history.push(TabHistoryEntry(targetUrl, ""))
        }
        updateTab(tabId) {
            it.copy(
                url = targetUrl,
                title = if (it.url == targetUrl) it.title else "",
                isHome = false,
                isPendingWindow = false,
                history = nextHistory,
                isLoading = true,
                progress = 10,
                blockedAdsCount = 0,
            )
        }
        removeThumbnail(tabId)
        clearTabSniffedMedia(tabId)
        clearDevToolsNetwork(tabId)
        val pooled = getOrCreatePooledWebView(tabId, tab.isIncognito, autoLoadCurrent = false)
        val view = pooled.webView
        pooled.mirror.onHistoryMutated(oldIndex, dropped)
        pooled.mirror.onAppLoadUrl(nextHistory.currentIndex, targetUrl)
        if (tabId == _activeTabId.value) {
            view.onResume()
            callbacks.onAttachWebViewToTab(tabId, view)
        }
        if (!view.url.isNullOrBlank() && view.url != "about:blank") {
            view.stopLoading()
        }
        view.visibility = View.INVISIBLE
        applySite(tabId, view, targetUrl)
        applyUserAgent(view.settings, tab.isDesktopUa)
        view.loadUrl(targetUrl)
    }

    fun openUrlInActiveOrNewTab(url: String, isIncognito: Boolean? = null): String {
        val current = activeTab
        if (current != null && (isIncognito == null || current.isIncognito == isIncognito)) {
            navigate(current.id, url)
            return current.id
        }
        return createTab(url = url, isIncognito = isIncognito ?: false, switchTo = true)
    }

    fun goHome(tabId: String) {
        val tab = _tabs.value.firstOrNull { it.id == tabId } ?: return
        if (tab.isHome && !tab.isPendingWindow) return
        val oldIndex = tab.history.currentIndex
        val (nextHistory, dropped) = if (tab.isPendingWindow) {
            TabHistory.Home to 0
        } else {
            tab.history.pushHome()
        }
        val pooled = liveWebViews[tabId]
        val view = pooled?.webView
        view?.stopLoading()
        view?.onPause()
        view?.visibility = View.INVISIBLE
        pooled?.mirror?.onHistoryMutated(oldIndex, dropped)
        pooled?.mirror?.onShowHome()
        updateTab(tabId) {
            it.copy(
                url = "",
                title = "",
                favicon = null,
                isHome = true,
                isPendingWindow = false,
                history = nextHistory,
                isLoading = false,
                progress = 0,
                findMatchIndex = 0,
                findMatchCount = 0,
            )
        }
        removeThumbnail(tabId)
    }

    fun reload(tabId: String) {
        val tab = _tabs.value.firstOrNull { it.id == tabId } ?: return
        if (tab.isHome) return
        val pooled = getOrCreatePooledWebView(tabId, tab.isIncognito, autoLoadCurrent = false)
        val wv = pooled.webView
        if (tabId == _activeTabId.value) {
            wv.onResume()
            callbacks.onAttachWebViewToTab(tabId, wv)
        }
        if ((wv.visibility == View.INVISIBLE || wv.url.isNullOrBlank()) && tab.url.isNotBlank()) {
            pooled.mirror.onAppLoadUrl(tab.history.currentIndex, tab.url)
            wv.loadUrl(tab.url)
        } else {
            wv.reload()
        }
    }

    fun stopLoading(tabId: String) {
        val tab = _tabs.value.firstOrNull { it.id == tabId } ?: return
        val view = liveWebViews[tabId]?.webView
        if (view?.visibility == View.INVISIBLE && !tab.isHome) {
            if (tab.canGoBack) {
                goBack(tabId)
                return
            }
            view.stopLoading()
            updateTab(tabId) {
                it.copy(
                    url = it.history.url,
                    title = it.history.title,
                    isLoading = false,
                )
            }
            if (!tab.history.isHome) view.visibility = View.VISIBLE
            return
        }
        view?.stopLoading()
        updateTab(tabId) {
            it.copy(
                url = it.history.url,
                title = it.history.title,
                isLoading = false,
            )
        }
    }

    fun goBack(tabId: String): Boolean {
        val tab = _tabs.value.firstOrNull { it.id == tabId } ?: return false
        val previous = tab.history.goBack()
        if (previous != null) {
            applyHistoryTransition(tabId, tab, previous)
            return true
        }
        val opener = tab.openerTabId
        if (opener != null && tab.hasOpener(_tabs.value)) {
            selectTab(opener)
            return true
        }
        return false
    }

    fun goForward(tabId: String): Boolean {
        val tab = _tabs.value.firstOrNull { it.id == tabId } ?: return false
        val next = tab.history.goForward() ?: return false
        applyHistoryTransition(tabId, tab, next)
        return true
    }

    private fun applyHistoryTransition(tabId: String, previousTab: BrowserTabState, nextHistory: TabHistory) {
        if (nextHistory.isHome) {
            val pooled = liveWebViews[tabId]
            val view = pooled?.webView
            view?.stopLoading()
            view?.onPause()
            view?.visibility = View.INVISIBLE
            pooled?.mirror?.onShowHome()
            updateTab(tabId) {
                it.copy(
                    url = "",
                    title = "",
                    favicon = null,
                    isHome = true,
                    isPendingWindow = false,
                    history = nextHistory,
                    isLoading = false,
                    progress = 0,
                    findMatchIndex = 0,
                    findMatchCount = 0,
                )
            }
            removeThumbnail(tabId)
            return
        }
        val pooled = getOrCreatePooledWebView(tabId, previousTab.isIncognito, autoLoadCurrent = false)
        if (pooled.mirror.hasPendingNavigation) {
            pooled.webView.stopLoading()
        }
        updateTab(tabId) {
            it.copy(
                url = nextHistory.url,
                title = nextHistory.title,
                favicon = null,
                isHome = false,
                isPendingWindow = false,
                history = nextHistory,
                findMatchIndex = 0,
                findMatchCount = 0,
            )
        }
        removeThumbnail(tabId)
        clearTabSniffedMedia(tabId)
        clearDevToolsNetwork(tabId)
        if (tabId == _activeTabId.value) {
            pooled.webView.onResume()
            callbacks.onAttachWebViewToTab(tabId, pooled.webView)
        }
        executeWebNavigation(tabId, previousTab, nextHistory, pooled, fromHome = previousTab.isHome)
    }

    private fun executeWebNavigation(
        tabId: String,
        tab: BrowserTabState,
        targetHistory: TabHistory,
        pooled: PooledWebView,
        fromHome: Boolean,
    ) {
        val view = pooled.webView
        applySite(tabId, view, targetHistory.url)
        applyUserAgent(view.settings, tab.isDesktopUa)
        when (val action = pooled.mirror.planNavigationTo(targetHistory.currentIndex, targetHistory.current, view.historySnapshot())) {
            WebNavigationAction.ShowHome -> {
                view.stopLoading()
                view.onPause()
                view.visibility = View.INVISIBLE
            }
            WebNavigationAction.RevealCurrent -> {
                updateTab(tabId) { it.copy(isLoading = false, progress = 100) }
                view.visibility = View.VISIBLE
            }
            is WebNavigationAction.GoBackOrForward -> {
                if (view.canGoBackOrForward(action.delta)) {
                    updateTab(tabId) { it.copy(isLoading = true, progress = 10) }
                    view.visibility = if (fromHome) View.INVISIBLE else View.VISIBLE
                    view.goBackOrForward(action.delta)
                } else {
                    pooled.mirror.onAppLoadUrl(targetHistory.currentIndex, targetHistory.url)
                    updateTab(tabId) { it.copy(isLoading = true, progress = 10) }
                    if (!view.url.isNullOrBlank() && view.url != "about:blank") {
                        view.stopLoading()
                    }
                    view.visibility = View.INVISIBLE
                    view.loadUrl(targetHistory.url)
                }
            }
            is WebNavigationAction.LoadUrl -> {
                updateTab(tabId) { it.copy(isLoading = true, progress = 10) }
                if (!view.url.isNullOrBlank() && view.url != "about:blank") {
                    view.stopLoading()
                }
                view.visibility = View.INVISIBLE
                view.loadUrl(action.url)
            }
        }
    }

    fun toggleDesktopUa(tabId: String) {
        val tab = _tabs.value.firstOrNull { it.id == tabId } ?: return
        val nextDesktop = !tab.isDesktopUa
        updateTab(tabId) { it.copy(isDesktopUa = nextDesktop) }
        liveWebViews[tabId]?.let { pooled ->
            val wv = pooled.webView
            applyUserAgent(wv.settings, nextDesktop)
            syncDocumentStartScripts(pooled)
            if (!tab.isHome) {
                val currentItem = runCatching { wv.copyBackForwardList().currentItem }.getOrNull()
                val currentUrl = currentItem?.url.orEmpty().ifBlank { wv.url.orEmpty().ifBlank { tab.url } }
                val originalUrl = currentItem?.originalUrl.orEmpty()
                val targetUrl = if (nextDesktop) {
                    DesktopMode.resolveDesktopToggleUrl(currentUrl, originalUrl) ?: currentUrl
                } else {
                    currentUrl
                }
                if (targetUrl.startsWith("http://", ignoreCase = true) ||
                    targetUrl.startsWith("https://", ignoreCase = true)
                ) {
                    if (!wv.url.isNullOrBlank() && wv.url != "about:blank") {
                        wv.stopLoading()
                    }
                    pooled.pendingOverviewReset = nextDesktop
                    pooled.mirror.onAppLoadUrl(tab.history.currentIndex, targetUrl)
                    wv.loadUrl(targetUrl, DESKTOP_TOGGLE_HEADERS)
                } else {
                    pooled.pendingOverviewReset = nextDesktop
                    wv.reload()
                }
            }
        }
    }

    fun toggleIncognito() {
        val privateTabs = _tabs.value.filter { it.isIncognito }
        if (activeTab?.isIncognito == true) {
            lastRegularId?.let(::selectTab)
            closeTabs(privateTabs.mapTo(mutableSetOf()) { it.id })
        } else {
            val existing = privateTabs.lastOrNull()
            if (existing == null) createTab(isIncognito = true) else selectTab(existing.id)
        }
    }

    fun closeTab(tabId: String) = closeTabs(setOf(tabId))

    fun closeTabs(ids: Set<String>) {
        val currentList = _tabs.value
        val remaining = currentList.filterNot { it.id in ids }
        if (remaining.size == currentList.size) return
        val active = activeTab
        currentList.forEachIndexed { index, tab ->
            if (tab.id in ids) releaseTab(tab, index)
        }
        _sniffedMediaByTab.update { it - ids }
        _devtoolsNetworkByTab.update { it - ids }
        evictThumbnails(ids)
        _tabs.value = remaining
        if (currentList.any { it.isIncognito } && remaining.none { it.isIncognito }) {
            cleanupIncognitoProfile()
        }
        if (active != null && active.id in ids) {
            val next = currentList.nextTabAfterClosing(currentList.indexOf(active), ids)
            if (next == null) createTab() else selectTab(next.id)
        }
    }

    private fun releaseTab(targetTab: BrowserTabState, index: Int) {
        val tabId = targetTab.id
        val pooled = liveWebViews.remove(tabId)
        val savedState = pooled?.saveState() ?: savedWebViewBundles.remove(tabId)
        if (pooled != null) {
            if (_activeTabId.value == tabId) {
                callbacks.onDetachWebViewFromTab(tabId, pooled.webView)
            }
            destroyPooledWebView(pooled)
        }

        if (!targetTab.isIncognito) {
            if (closedTabStack.size >= MAX_CLOSED_STACK) {
                closedTabStack.removeFirst()
            }
            val keepState = savedState.takeIf { closedTabStack.size < MAX_CLOSED_BUNDLES }
            closedTabStack.addLast(ClosedTabEntry(targetTab.copy(favicon = null), index, keepState))
            if (closedTabStack.size > MAX_CLOSED_BUNDLES) {
                val trimIdx = closedTabStack.size - MAX_CLOSED_BUNDLES - 1
                if (trimIdx >= 0 && closedTabStack[trimIdx].savedState != null) {
                    closedTabStack[trimIdx] = closedTabStack[trimIdx].copy(savedState = null)
                }
            }
            _canReopenClosedTab.value = true
        }
    }

    fun reopenLastClosedTab(): String? {
        val entry = closedTabStack.removeLastOrNull() ?: return null
        _canReopenClosedTab.value = closedTabStack.isNotEmpty()
        val restored = entry.state.copy(isLoading = false, progress = 0)
        if (entry.savedState != null) {
            savedWebViewBundles[restored.id] = entry.savedState
        }
        _tabs.update { current ->
            val mutable = current.toMutableList()
            val insertAt = entry.index.coerceIn(0, mutable.size)
            mutable.add(insertAt, restored)
            mutable
        }
        selectTab(restored.id)
        return restored.id
    }

    fun findInPage(tabId: String, query: String) {
        val wv = liveWebViews[tabId]?.webView ?: return
        if (query.isEmpty()) {
            clearFindInPage(tabId)
        } else {
            wv.findAllAsync(query)
        }
    }

    fun findNext(tabId: String, forward: Boolean = true) {
        liveWebViews[tabId]?.webView?.findNext(forward)
    }

    fun clearFindInPage(tabId: String) {
        liveWebViews[tabId]?.webView?.clearMatches()
        updateTab(tabId) { it.copy(findMatchIndex = 0, findMatchCount = 0) }
    }

    fun extractReaderArticle(tabId: String, onResult: (ReaderArticle?) -> Unit) {
        val wv = liveWebViews[tabId]?.webView
        val script = pluginHost.buildReaderExtractJs() ?: ReaderPlugin.EXTRACT_EXPRESSION_JS
        if (wv == null) {
            onResult(null)
            return
        }
        wv.evaluateJavascript(script) { raw ->
            onResult(ReaderPlugin.parseArticleJson(raw))
        }
    }

    fun evaluateJavascript(tabId: String, script: String, onResult: ((String?) -> Unit)? = null) {
        val wv = liveWebViews[tabId]?.webView
        if (wv == null) {
            onResult?.invoke(null)
            return
        }
        wv.evaluateJavascript(script) { value -> onResult?.invoke(value) }
    }

    suspend fun evaluateJs(tabId: String, script: String): String? = withContext(Dispatchers.Main.immediate) {
        val wv = liveWebViews[tabId]?.webView ?: return@withContext null
        suspendCancellableCoroutine { cont ->
            wv.evaluateJavascript(script) { raw ->
                if (cont.isActive) cont.resume(raw)
            }
        }
    }

    fun clearDevToolsLogs() {
        _devtoolsLogs.value = emptyList()
    }

    fun clearDevToolsNetwork(tabId: String) {
        _devtoolsNetworkByTab.update { it - tabId }
    }

    fun clearTabSniffedMedia(tabId: String) {
        _sniffedMediaByTab.update { it - tabId }
        updateTab(tabId) { it.copy(sniffedMediaCount = 0) }
    }

    fun consumePickedElement() {
        _pickedElement.value = null
    }

    fun ensureDevToolsInjected(tabId: String) {
        val wv = liveWebViews[tabId]?.webView ?: return
        wv.evaluateJavascript(pluginHost.buildDevToolsDocumentStartJs(), null)
    }

    suspend fun evaluateDevToolsJs(tabId: String, script: String): String? = withContext(Dispatchers.Main.immediate) {
        val wv = liveWebViews[tabId]?.webView ?: return@withContext null
        val wrapped = """
            (function() {
                if (!window.__yuukaDevToolsAi || !window.__yuukaDevToolsNet) {
                    ${pluginHost.buildDevToolsDocumentStartJs()}
                }
                return ($script);
            })()
        """.trimIndent()
        suspendCancellableCoroutine { cont ->
            wv.evaluateJavascript(wrapped) { raw ->
                if (cont.isActive) cont.resume(raw)
            }
        }
    }

    suspend fun evaluateDevToolsAsync(tabId: String, code: String, timeoutMs: Long = 8000L): String {
        val safeTimeout = timeoutMs.coerceIn(100L, 30_000L)
        val token = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<String>()
        pendingAiEvals[token] = deferred
        try {
            val invoked = withContext(Dispatchers.Main.immediate) {
                val wv = liveWebViews[tabId]?.webView ?: return@withContext false
                val script = """
                    (function() {
                        if (!window.__yuukaDevToolsAi || !window.__yuukaDevToolsNet) {
                            ${pluginHost.buildDevToolsDocumentStartJs()}
                        }
                        if (window.__yuukaDevToolsAi && window.__yuukaDevToolsAi.evalAsync) {
                            window.__yuukaDevToolsAi.evalAsync(${JSONObject.quote(token)}, ${JSONObject.quote(code)}, $safeTimeout);
                            return true;
                        }
                        return false;
                    })()
                """.trimIndent()
                suspendCancellableCoroutine { cont ->
                    wv.evaluateJavascript(script) { raw ->
                        if (cont.isActive) cont.resume(raw == "true")
                    }
                }
            }
            if (!invoked) {
                return JSONObject().put("ok", false).put("value", "No active WebView").toString()
            }
            return withTimeoutOrNull(safeTimeout + 1500L) { deferred.await() }
                ?: JSONObject().put("ok", false).put("value", "Evaluation timed out after ${safeTimeout}ms").toString()
        } finally {
            pendingAiEvals.remove(token)
        }
    }

    suspend fun runUserscriptPreview(
        tabId: String,
        metadata: UserscriptMetadata,
        sourceCode: String,
        verifyJs: String? = null,
        timeoutMs: Long = 8_000L,
    ): String {
        val body = UserscriptCodeExtractor.extractBodyForPreview(sourceCode)
        if (body.isBlank()) {
            return JSONObject().put("ok", false).put("error", "Userscript body is empty").toString()
        }
        val safeTimeout = timeoutMs.coerceIn(500L, 20_000L)
        val token = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<String>()
        pendingAiEvals[token] = deferred
        val startedAtMs = System.currentTimeMillis()
        try {
            val initError = withContext(Dispatchers.Main.immediate) {
                val wv = liveWebViews[tabId]?.webView ?: return@withContext "No active WebView"
                suspend fun evalRaw(js: String): String? = suspendCancellableCoroutine { cont ->
                    wv.evaluateJavascript(js) { raw ->
                        if (cont.isActive) cont.resume(raw)
                    }
                }
                evalRaw(
                    """
                    (function() {
                        if (!window.__yuukaDevToolsAi || !window.__yuukaDevToolsNet) {
                            ${pluginHost.buildDevToolsDocumentStartJs()}
                        }
                        ${UserscriptPreviewJs.RUNTIME_INIT_JS}
                        if (window.__yuukaUserscriptPreview) {
                            window.__yuukaUserscriptPreview._pendingFn = null;
                            window.__yuukaUserscriptPreview._verifyFn = null;
                        }
                        return true;
                    })()
                    """.trimIndent(),
                )
                val regStatus = evalRaw(UserscriptPreviewJs.buildRegisterScriptFnJs(body))
                if (regStatus?.trim()?.removeSurrounding("\"") != "registered") {
                    val recentErr = _devtoolsLogs.value
                        .lastOrNull {
                            it.tabId == tabId &&
                                it.level.equals("error", ignoreCase = true) &&
                                it.timestampMs >= startedAtMs - 100L
                        }
                        ?.message
                        ?.takeIf { it.isNotBlank() }
                    return@withContext recentErr ?: "SyntaxError in userscript body"
                }
                val cleanVerify = verifyJs?.trim().orEmpty()
                if (cleanVerify.isNotEmpty()) {
                    val exprStatus = evalRaw(UserscriptPreviewJs.buildRegisterVerifyFnJs(cleanVerify, asExpression = true))
                    if (exprStatus?.trim()?.removeSurrounding("\"") != "registered") {
                        evalRaw(UserscriptPreviewJs.buildRegisterVerifyFnJs(cleanVerify, asExpression = false))
                    }
                }
                val metaJson = JSONObject()
                    .put("name", metadata.name)
                    .put("namespace", metadata.namespace)
                    .put("version", metadata.version)
                    .put("matches", org.json.JSONArray(metadata.matches))
                    .put("grants", org.json.JSONArray(metadata.grants))
                    .toString()
                val scheduled = evalRaw(UserscriptPreviewJs.buildRunPendingJs(token, metaJson, safeTimeout))
                if (scheduled?.trim()?.removeSurrounding("\"") != "scheduled") {
                    return@withContext "Unable to start userscript preview runtime"
                }
                null
            }
            if (initError != null) {
                return JSONObject().put("ok", false).put("error", initError).toString()
            }
            return withTimeoutOrNull(safeTimeout + 2_000L) { deferred.await() }
                ?: JSONObject().put("ok", false).put("error", "Preview timed out after ${safeTimeout}ms").toString()
        } finally {
            pendingAiEvals.remove(token)
        }
    }

    suspend fun revertUserscriptPreview(tabId: String): String = withContext(Dispatchers.Main.immediate) {
        val wv = liveWebViews[tabId]?.webView
            ?: return@withContext JSONObject().put("reverted", false).toString()
        suspendCancellableCoroutine { cont ->
            wv.evaluateJavascript(UserscriptPreviewJs.REVERT_JS) { raw ->
                val decoded = runCatching {
                    when (val token = JSONTokener(raw.orEmpty()).nextValue()) {
                        is String -> token
                        is JSONObject -> token.toString()
                        else -> JSONObject().put("reverted", false).toString()
                    }
                }.getOrDefault(JSONObject().put("reverted", false).toString())
                if (cont.isActive) cont.resume(decoded)
            }
        }
    }

    suspend fun captureWebViewBitmap(tabId: String, maxEdge: Int = 1280): Bitmap? =
        withContext(Dispatchers.Main.immediate) {
            val tab = _tabs.value.firstOrNull { it.id == tabId } ?: return@withContext null
            val wv = liveWebViews[tabId]?.webView ?: return@withContext null
            val width = wv.width
            val height = wv.height
            if (tab.isHome || wv.visibility != View.VISIBLE || width <= 0 || height <= 0) {
                return@withContext null
            }
            val safeEdge = maxEdge.coerceIn(128, 2048)
            val maxSide = maxOf(width, height)
            val scale = if (maxSide > safeEdge) safeEdge.toFloat() / maxSide.toFloat() else 1f
            val targetW = (width * scale).toInt().coerceAtLeast(1)
            val targetH = (height * scale).toInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            try {
                // WebView.draw captures live unblurred web content even when modal sheets are stacked above it.
                val canvas = Canvas(bitmap)
                canvas.drawColor(if (darkModeEnabled) 0xFF181A1F.toInt() else Color.WHITE)
                canvas.scale(scale, scale)
                canvas.translate(-wv.scrollX.toFloat(), -wv.scrollY.toFloat())
                wv.draw(canvas)
                bitmap
            } catch (_: Throwable) {
                bitmap.recycle()
                null
            }
        }

    suspend fun fetchTabImageBytes(tabId: String, imageUrl: String): Pair<ByteArray, String?>? {
        val url = imageUrl.trim().toHttpUrlOrNull() ?: return null
        if (!url.isHttps && url.scheme != "http") return null
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        val (pageUrl, userAgent, isIncognito) = withContext(Dispatchers.Main.immediate) {
            val tab = _tabs.value.firstOrNull { it.id == tabId } ?: return@withContext null
            val wv = liveWebViews[tabId]?.webView
            Triple(tab.url, wv?.settings?.userAgentString.orEmpty(), tab.isIncognito)
        } ?: return null
        val page = pageUrl.toHttpUrlOrNull()
        val sameOrigin = page != null &&
            url.host == page.host &&
            url.scheme == page.scheme &&
            url.port == page.port
        val cookies = runCatching {
            if (sameOrigin) activeCookieManager(isIncognito).getCookie(url.toString()) else null
        }.getOrNull()
        return withContext(Dispatchers.IO) {
            val client = SharedHttp.client.newBuilder()
                .callTimeout(15, TimeUnit.SECONDS)
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .followSslRedirects(false)
                .build()
            val req = Request.Builder()
                .url(url)
                .apply {
                    if (userAgent.isNotBlank()) header("User-Agent", userAgent)
                    if (page != null && (!page.isHttps || url.isHttps)) {
                        val origin = page.resolve("/")?.newBuilder()?.username("")?.password("")?.build()?.toString()
                        if (origin != null) header("Referer", origin)
                    }
                    if (!cookies.isNullOrBlank()) header("Cookie", cookies)
                    header("Accept", "image/*,*/*;q=0.8")
                }
                .build()
            runCatching {
                client.newCall(req).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val bytes = response.readBodyBytesCapped(16L * 1024L * 1024L)
                    if (bytes.isEmpty()) return@use null
                    val mime = response.header("Content-Type")?.substringBefore(';')?.trim()?.ifBlank { null }
                    bytes to mime
                }
            }.getOrNull()
        }
    }

    suspend fun resolveTabBlobImageDataUrl(
        tabId: String,
        blobUrl: String,
        maxEdge: Int = 1280,
    ): String? {
        if (!blobUrl.startsWith("blob:", ignoreCase = true)) return null
        val safeEdge = maxEdge.coerceIn(128, 2048)
        val token = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<String>()
        pendingAiEvals[token] = deferred
        try {
            val scheduled = withContext(Dispatchers.Main.immediate) {
                val wv = liveWebViews[tabId]?.webView ?: return@withContext false
                val script = """
                    (function() {
                        if (!window.__yuukaDevToolsAi || !window.__yuukaDevToolsNet) {
                            ${pluginHost.buildDevToolsDocumentStartJs()}
                        }
                        if (window.__yuukaDevToolsAi && window.__yuukaDevToolsAi.resolveBlobImageAsync) {
                            return window.__yuukaDevToolsAi.resolveBlobImageAsync(
                                ${JSONObject.quote(token)},
                                ${JSONObject.quote(blobUrl)},
                                $safeEdge
                            );
                        }
                        return 'unavailable';
                    })()
                """.trimIndent()
                suspendCancellableCoroutine { cont ->
                    wv.evaluateJavascript(script) { raw ->
                        if (cont.isActive) cont.resume(raw?.trim()?.removeSurrounding("\"") == "scheduled")
                    }
                }
            }
            if (!scheduled) return null
            val raw = withTimeoutOrNull(9_500L) { deferred.await() } ?: return null
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
            if (!obj.optBoolean("ok", false)) return null
            return obj.optString("dataUrl").takeIf { it.startsWith("data:image/", ignoreCase = true) }
        } finally {
            pendingAiEvals.remove(token)
        }
    }

    fun cookiesForTabUrl(tabId: String, url: String): List<Pair<String, String>> {
        if (url.isBlank()) return emptyList()
        val isIncognito = _tabs.value.firstOrNull { it.id == tabId }?.isIncognito ?: return emptyList()
        val raw = runCatching { activeCookieManager(isIncognito).getCookie(url) }.getOrNull().orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split(';').mapNotNull { part ->
            val trimmed = part.trim()
            val eq = trimmed.indexOf('=')
            if (eq <= 0) null else trimmed.substring(0, eq).trim() to trimmed.substring(eq + 1)
        }
    }

    fun executeDevToolsConsole(tabId: String, expression: String) {
        val trimmed = expression.trim()
        if (trimmed.isEmpty()) return
        appendDevToolsLog(tabId, "cmd", trimmed, "")
        val wv = liveWebViews[tabId]?.webView ?: run {
            appendDevToolsLog(tabId, "error", "No active WebView", "")
            return
        }
        val script = """
            (function() {
                ${pluginHost.buildDevToolsDocumentStartJs()}
                return window.__yuukaDevTools.evalCommand(${JSONObject.quote(trimmed)});
            })()
        """.trimIndent()
        wv.evaluateJavascript(script) { raw ->
            val parsed = runCatching {
                val unwrapped = JSONTokener(raw.orEmpty()).nextValue()
                when (unwrapped) {
                    is JSONObject -> unwrapped
                    is String -> JSONObject(unwrapped)
                    else -> null
                }
            }.getOrNull()
            if (parsed != null) {
                val ok = parsed.optBoolean("ok", true)
                val value = parsed.optString("value", "undefined")
                appendDevToolsLog(tabId, if (ok) "result" else "error", value, "")
            } else if (!raw.isNullOrBlank() && raw != "null") {
                appendDevToolsLog(tabId, "result", raw, "")
            }
        }
    }

    fun triggerMediaScan(tabId: String) {
        val wv = liveWebViews[tabId]?.webView ?: return
        wv.evaluateJavascript(pluginHost.buildMediaScanJs(), null)
    }

    fun startElementPicker(tabId: String) {
        val wv = liveWebViews[tabId]?.webView ?: return
        val script = """
            (function() {
                ${pluginHost.buildDevToolsDocumentStartJs()}
                if (window.__yuukaDevTools && window.__yuukaDevTools.startPicker) {
                    window.__yuukaDevTools.startPicker();
                }
            })()
        """.trimIndent()
        wv.evaluateJavascript(script, null)
    }

    fun stopElementPicker(tabId: String) {
        val wv = liveWebViews[tabId]?.webView ?: return
        wv.evaluateJavascript("if (window.__yuukaDevTools && window.__yuukaDevTools.stopPicker) window.__yuukaDevTools.stopPicker();", null)
    }

    fun openExternalUrl(url: String): Boolean {
        if (url.isBlank()) return false
        return try {
            val intent = if (url.startsWith("intent://", ignoreCase = true)) {
                Intent.parseUri(url, Intent.URI_INTENT_SCHEME).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    component = null
                    selector = null
                }
            } else {
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val resolved = intent.resolveActivity(context.packageManager)
            if (resolved != null) {
                context.startActivity(intent)
                true
            } else {
                val fallbackUrl = intent.getStringExtra("browser_fallback_url")
                if (!fallbackUrl.isNullOrBlank() &&
                    (fallbackUrl.startsWith("http://") || fallbackUrl.startsWith("https://"))
                ) {
                    openUrlInActiveOrNewTab(fallbackUrl)
                    true
                } else {
                    false
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    fun getLiveWebView(tabId: String): WebView? = liveWebViews[tabId]?.webView

    suspend fun regularSession(): List<SessionTabEntity> {
        val tabs = _tabs.value
        val selected = lastRegularId
        return withContext(Dispatchers.Default) { tabs.regularSession(selected) }
    }

    suspend fun sessionForBackup(account: String): List<SessionTabEntity>? {
        if (account == activeAccountId) return regularSession()
        val session = accountSessions[account] ?: return null
        return withContext(Dispatchers.Default) { session.tabs.regularSession(session.lastRegularId) }
    }

    fun restoreSession(account: String, restored: List<BrowserTabState>, selectedId: String?) {
        val cached = accountSessions[account]
        val current = if (account == activeAccountId) _tabs.value else cached?.tabs.orEmpty()
        val incognito = current.filter { it.isIncognito }
        val tabs = restored.ifEmpty { listOf(BrowserTabState(UUID.randomUUID().toString())) }
        require(tabs.none { tab -> incognito.any { it.id == tab.id } })
        val selected = selectedId?.takeIf { id -> tabs.any { it.id == id } } ?: tabs.first().id
        if (account != activeAccountId) {
            accountSessions[account] = AccountTabSession(tabs + incognito, selected, selected, hashMapOf(), emptyList())
            return
        }
        for (tab in current.filterNot { it.isIncognito }) {
            val pooled = liveWebViews.remove(tab.id) ?: continue
            if (_activeTabId.value == tab.id) callbacks.onDetachWebViewFromTab(tab.id, pooled.webView)
            destroyPooledWebView(pooled)
        }
        savedWebViewBundles.clear()
        closedTabStack.clear()
        clearPageFrames()
        _canReopenClosedTab.value = false
        _sniffedMediaByTab.update { items -> items.filterKeys { key -> incognito.any { it.id == key } } }
        _devtoolsNetworkByTab.update { items -> items.filterKeys { key -> incognito.any { it.id == key } } }
        _tabs.value = tabs + incognito
        selectTab(selected)
    }

    fun startSession(saved: List<BrowserTabState>, selectedId: String?, startUrl: String?, launchUrl: String?) {
        if (_tabs.value.isEmpty()) {
            _tabs.value = saved
            lastRegularId = selectedId ?: saved.lastOrNull()?.id
            if (launchUrl == null) {
                val selected = lastRegularId
                if (selected == null) createTab(url = startUrl) else selectTab(selected)
            }
        }
        if (launchUrl != null) {
            val id = createTab(url = launchUrl)
            if (activeTab == null) selectTab(id)
        }
    }

    fun switchAccount(nextAccountId: String) {
        val safeAccountId = if (AccountIds.isValid(nextAccountId)) nextAccountId else AccountIds.DEFAULT
        if (safeAccountId == activeAccountId) return

        val currentActiveId = _activeTabId.value
        if (currentActiveId != null) {
            liveWebViews[currentActiveId]?.let { pooled ->
                callbacks.onDetachWebViewFromTab(currentActiveId, pooled.webView)
            }
        }

        liveWebViews.values.toList().forEach { pooled ->
            pooled.saveState()?.let { savedWebViewBundles[pooled.tabId] = it }
            destroyPooledWebView(pooled)
        }
        liveWebViews.clear()
        _sniffedMediaByTab.value = emptyMap()
        _devtoolsLogs.value = emptyList()
        _devtoolsNetworkByTab.value = emptyMap()

        accountSessions[activeAccountId] = AccountTabSession(
            tabs = _tabs.value.map { it.copy(favicon = null) },
            activeTabId = currentActiveId,
            lastRegularId = lastRegularId,
            savedBundles = HashMap(),
            closedTabs = emptyList(),
        )
        clearPageFrames()
        savedWebViewBundles.clear()
        closedTabStack.clear()

        activeAccountId = safeAccountId
        passwords.update(PasswordState(safeAccountId))
        val targetSession = accountSessions.remove(safeAccountId)
        lastRegularId = targetSession?.lastRegularId
        if (targetSession != null && targetSession.tabs.isNotEmpty()) {
            savedWebViewBundles.putAll(targetSession.savedBundles)
            closedTabStack.addAll(targetSession.closedTabs)
            _canReopenClosedTab.value = closedTabStack.isNotEmpty()
            _tabs.value = targetSession.tabs
            _activeTabId.value = null
            selectTab(targetSession.activeTabId ?: targetSession.tabs.first().id)
        } else {
            _canReopenClosedTab.value = false
            _tabs.value = emptyList()
            _activeTabId.value = null
        }
    }

    fun deleteAccountProfile(accountId: String) {
        accountSessions.remove(accountId)
        if (accountId == AccountIds.DEFAULT || !WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            return
        }
        runCatching {
            val store = ProfileStore.getInstance()
            val profileName = "$ACCOUNT_PROFILE_PREFIX$accountId"
            val profile = store.getProfile(profileName)
            profile?.cookieManager?.removeAllCookies(null)
            profile?.webStorage?.deleteAllData()
            store.deleteProfile(profileName)
        }
    }

    fun destroyAll() {
        liveWebViews.values.toList().forEach { pooled ->
            if (_activeTabId.value == pooled.tabId) {
                callbacks.onDetachWebViewFromTab(pooled.tabId, pooled.webView)
            }
            destroyPooledWebView(pooled)
        }
        liveWebViews.clear()
        savedWebViewBundles.clear()
        clearPageFrames()
        if (_tabs.value.any { it.isIncognito }) cleanupIncognitoProfile()
        scope.cancel()
    }

    private fun clearPageFrames() {
        captureSequence++
        transitionFrames.evictAll()
        thumbnailCache.evictAll()
        _thumbnailVersion.update { it + 1 }
    }

    fun onUiVisible() {
        backgroundTrim?.cancel()
        backgroundTrim = null
    }

    fun onUiHidden() {
        captureSequence++
        transitionFrames.evictAll()
        imagePreviewCache.clear()
        liveWebViews.values.forEach { it.imagePreviews.clear() }
        thumbnailCache.trimToSize(thumbnailCache.maxSize() / 2)
        _thumbnailVersion.update { it + 1 }
        if (backgroundTrim?.isActive == true) return
        backgroundTrim = scope.launch {
            delay(120_000)
            while (liveWebViews.size > memoryPolicy.hotCount + 1) {
                rebalanceTabs(limit = liveWebViews.size - 1)
                delay(250)
            }
        }
    }

    fun trimMemory(level: Int) {
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) onUiHidden()
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            rebalanceTabs(limit = 1)
            clearPageFrames()
            while (savedWebViewBundles.size > 4) {
                val firstKey = savedWebViewBundles.keys.firstOrNull() ?: break
                savedWebViewBundles.remove(firstKey)
            }
            accountSessions.replaceAll { _, session ->
                session.copy(savedBundles = HashMap(), closedTabs = emptyList())
            }
        }
    }

    private fun getOrCreatePooledWebView(
        tabId: String,
        isIncognito: Boolean,
        autoLoadCurrent: Boolean = true,
    ): PooledWebView {
        liveWebViews[tabId]?.let { return it }
        val webView = createConfiguredWebView(tabId, isIncognito)
        val pooled = PooledWebView(tabId, webView, isIncognito, PageImagePreviews(webView, scope, imagePreviewCache))
        liveWebViews[tabId] = pooled
        syncDocumentStartScripts(pooled)
        val memory = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(memory)
        val limit = when {
            memory.lowMemory -> 2
            memory.availMem < memory.threshold * 2 -> memoryPolicy.hotCount + 1
            else -> memoryPolicy.capacity
        }
        rebalanceTabs(limit)

        val savedState = savedWebViewBundles.remove(tabId)
        val tab = _tabs.value.firstOrNull { it.id == tabId }
        applySite(tabId, webView, tab?.url.orEmpty())
        if (savedState != null) {
            pooled.pendingPosition = savedState.readingPosition
            webView.restoreState(savedState.bundle)
            pooled.mirror.restore(savedState.mirror, webView.historySnapshot())
        } else if (autoLoadCurrent && tab != null && !tab.isHome && tab.url.isNotBlank()) {
            pooled.mirror.onAppLoadUrl(tab.history.currentIndex, tab.url)
            webView.loadUrl(tab.url)
        }
        return pooled
    }

    private fun WebView.historySnapshot(): WebBackForwardSnapshot {
        val list = copyBackForwardList()
        val urls = List(list.size) { index -> list.getItemAtIndex(index)?.url.orEmpty() }
        return WebBackForwardSnapshot(urls, list.currentIndex)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(tabId: String, isIncognito: Boolean): WebView {
        val webView = object : WebView(context) {
            var pressX = 0f
            var pressY = 0f

            override fun onTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    liveWebViews[tabId]?.let {
                        it.pendingPosition = null
                        it.pendingOverviewReset = false
                    }
                    pressX = event.x
                    pressY = event.y
                }
                return super.onTouchEvent(event)
            }

            override fun onProvideAutofillVirtualStructure(structure: ViewStructure, flags: Int) {
                if (importantForAutofill != IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS) {
                    super.onProvideAutofillVirtualStructure(structure, flags)
                }
            }
        }
        val profileName = targetProfileName(isIncognito)
        if (profileName != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            // Must be applied before any WebView navigation or storage access.
            runCatching { WebViewCompat.setProfile(webView, profileName) }
        }
        webView.setLayerType(View.LAYER_TYPE_NONE, null)

        val settings = webView.settings
        if (defaultMobileUserAgent == null) {
            defaultMobileUserAgent = settings.userAgentString
        }
        if (defaultMobileUserAgentMetadata == null && WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
            defaultMobileUserAgentMetadata = runCatching { WebSettingsCompat.getUserAgentMetadata(settings) }.getOrNull()
        }
        settings.javaScriptEnabled = jsEnabled
        settings.domStorageEnabled = true
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.setSupportMultipleWindows(true)
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.allowFileAccess = false
        settings.allowContentAccess = true
        settings.textZoom = textZoomPercent
        runCatching {
            val cm = activeCookieManager(isIncognito)
            cm.setAcceptCookie(cookiesEnabled)
            cm.setAcceptThirdPartyCookies(webView, cookiesEnabled && !blockThirdPartyCookies)
        }
        if (isIncognito) {
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            @Suppress("DEPRECATION")
            settings.saveFormData = false
        }

        val tab = _tabs.value.firstOrNull { it.id == tabId }
        val isDesktop = tab?.isDesktopUa == true
        applyUserAgent(settings, isDesktop)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, darkModeEnabled)
        }

        webView.addJavascriptInterface(PluginJsBridge(tabId), JS_BRIDGE_NAME)
        if (isIncognito) passwords.configure(webView, incognito = true) else passwords.attach(tabId, webView)
        userscriptBridge?.attachToWebView(tabId, webView)

        webView.setFindListener { activeMatchOrdinal, numberOfMatches, _ ->
            updateTab(tabId) {
                it.copy(
                    findMatchIndex = if (numberOfMatches > 0) activeMatchOrdinal + 1 else 0,
                    findMatchCount = numberOfMatches,
                )
            }
        }

        webView.setOnLongClickListener { view ->
            val wv = view as? WebView ?: return@setOnLongClickListener false
            val hit = wv.hitTestResult
            if (hit.type !in LINK_HIT_TYPES) return@setOnLongClickListener false
            if (hit.type == WebView.HitTestResult.IMAGE_TYPE || hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
                showLinkMenu(wv, hit, webView.pressX, webView.pressY)
            } else {
                wv.evaluateJavascript("window.__yuukaPageLongPress?.()") { handled ->
                    if (handled != "true" && activeTab?.id == tabId) showLinkMenu(wv, hit, webView.pressX, webView.pressY)
                }
            }
            true
        }

        webView.setDownloadListener { url, userAgent, contentDisposition, mimetype, contentLength ->
            if (isUserscriptInstallUrl(url)) {
                callbacks.onUserscriptInstallUrlDetected(url)
                return@setDownloadListener
            }
            val cookies = runCatching { activeCookieManager(isIncognito).getCookie(url).orEmpty() }.getOrDefault("")
            val referer = webView.url.orEmpty()
            callbacks.onRequestDownload(
                incognito = isIncognito,
                url = url,
                userAgent = userAgent.orEmpty(),
                contentDisposition = contentDisposition.orEmpty(),
                mimeType = mimetype.orEmpty(),
                contentLength = contentLength,
                cookies = cookies,
                referer = referer,
            )
        }

        webView.webViewClient = createWebViewClient(tabId)
        webView.webChromeClient = createWebChromeClient(tabId)
        return webView
    }

    private fun showLinkMenu(wv: WebView, hit: WebView.HitTestResult, x: Float, y: Float) {
        val page = wv.url
        val pooled = liveWebViews[activeTab?.id]?.takeIf { it.webView === wv } ?: return
        fun show(title: String, link: String?, source: String?) {
            val preview = source?.let(pooled.imagePreviews::request)
            val target = WebLinkContextTarget(title, link, preview, hit.type)
            if (preview == null) {
                callbacks.onLinkLongPressed(target)
                return
            }
            wv.captureImageOrigin(x, y, preview.source) { origin ->
                if (liveWebViews[activeTab?.id]?.webView === wv && wv.url == page) {
                    callbacks.onLinkLongPressed(target.copy(imageOrigin = origin))
                }
            }
        }
        when (hit.type) {
            WebView.HitTestResult.SRC_ANCHOR_TYPE,
            WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                val hrefHandler = object : Handler(Looper.getMainLooper()) {
                    override fun handleMessage(msg: Message) {
                        if (liveWebViews[activeTab?.id]?.webView !== wv || wv.url != page) return
                        val data = msg.data
                        val linkUrl = data.getString("url")
                            ?: if (hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE) hit.extra else null
                        val imageUrl = data.getString("src")?.takeIf { it.isNotBlank() }
                            ?: if (hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) hit.extra else null
                        show(data.getString("title").orEmpty(), linkUrl, imageUrl)
                    }
                }
                wv.requestFocusNodeHref(hrefHandler.obtainMessage())
            }
            WebView.HitTestResult.IMAGE_TYPE -> show("", null, hit.extra)
            WebView.HitTestResult.EMAIL_TYPE,
            WebView.HitTestResult.PHONE_TYPE -> show("", hit.extra, null)
        }
    }

    private fun createWebViewClient(tabId: String): WebViewClient = object : WebViewClient() {
        override fun shouldInterceptRequest(
            view: WebView,
            request: WebResourceRequest,
        ): WebResourceResponse? {
            if (!request.isForMainFrame) {
                val tab = _tabs.value.firstOrNull { it.id == tabId }
                if (tab != null) {
                    val rules = if (tab.isIncognito) tab.privateSites else sites
                    if (rules.isNotEmpty()) {
                        val blocked = rules[siteHost(tab.url)]?.blockedImages
                        val reqUrl = if (!blocked.isNullOrEmpty()) request.url?.toString() else null
                        if (reqUrl != null && imageRuleKey(reqUrl) in blocked!!) {
                            scope.launch {
                                if (liveWebViews[tabId]?.webView === view && view.url == tab.url) {
                                    updateTab(tabId) { it.copy(blockedAdsCount = it.blockedAdsCount + 1) }
                                    view.hideMarkedImage(reqUrl)
                                }
                            }
                            return WebResourceResponse("image/png", null, ByteArrayInputStream(byteArrayOf()))
                        }
                    }
                }
            }
            return pluginHost.onInterceptRequest(tabId, request)
        }

        override fun shouldOverrideUrlLoading(
            view: WebView,
            request: WebResourceRequest,
        ): Boolean {
            val url = request.url?.toString() ?: return false
            if (request.isForMainFrame && isUserscriptInstallUrl(url)) {
                callbacks.onUserscriptInstallUrlDetected(url)
                return true
            }
            val scheme = request.url?.scheme?.lowercase(Locale.US).orEmpty()
            if (scheme in INTERNAL_WEB_SCHEMES) {
                return false
            }
            if (pluginHost.onExternalScheme(url) == ExternalSchemeDecision.Block) {
                callbacks.onBlockedAppLink(url)
                return true
            }
            openExternalUrl(url)
            return true
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            val pooled = liveWebViews[tabId] ?: return
            if (pooled.webView !== view) return
            val existing = _tabs.value.firstOrNull { it.id == tabId } ?: return
            if (existing.isHome && !existing.isPendingWindow) return
            val result = pooled.mirror.onWebHistoryCommitted(
                tabHistory = existing.history,
                snapshot = view.historySnapshot(),
                committedUrl = url.orEmpty(),
                title = "",
                allowPendingHome = existing.isPendingWindow,
            )
            val committed = result.history
            if (result.revealIfHidden && !committed.isHome && view.visibility == View.INVISIBLE) {
                view.visibility = View.VISIBLE
            }
            updateTab(tabId) {
                if (it.isHome && !it.isPendingWindow) it else it.copy(
                    url = committed.url.ifBlank { it.url },
                    title = if (committed.isHome) "" else committed.title,
                    isHome = committed.isHome,
                    isPendingWindow = if (committed.isHome) it.isPendingWindow else false,
                    history = committed,
                )
            }
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            val pooled = liveWebViews[tabId] ?: return
            if (pooled.webView !== view) return
            val existingTab = _tabs.value.firstOrNull { it.id == tabId } ?: return
            if (existingTab.isHome && !existingTab.isPendingWindow) return
            pooled.imagePreviews.clear()
            pooled.mirror.onPageStarted()
            passwords.prompt.value?.let {
                if (it.tab == tabId && it.proposed == null) passwords.dismiss()
            }
            val currentUrl = url.orEmpty()
            val isRealPage = currentUrl.isNotBlank() && currentUrl != "about:blank"
            if (isRealPage && existingTab.isDesktopUa && pooled.pendingPosition == null) {
                pooled.pendingOverviewReset = true
            }
            applySite(tabId, view, currentUrl)
            val scaledFavicon = favicon?.let(::downsampleFavicon)
            if (currentUrl != existingTab.url) removeThumbnail(tabId)
            updateTab(tabId) {
                if (it.isHome && !it.isPendingWindow) return@updateTab it
                val nextHistory = if (it.isPendingWindow && isRealPage) {
                    TabHistory.of(currentUrl, "", isHome = false)
                } else {
                    it.history
                }
                it.copy(
                    url = currentUrl.ifBlank { it.url },
                    isHome = if (it.isPendingWindow && isRealPage) false else it.isHome,
                    isPendingWindow = if (it.isPendingWindow && isRealPage) false else it.isPendingWindow,
                    history = nextHistory,
                    isLoading = true,
                    progress = 10,
                    blockedAdsCount = 0,
                    findMatchIndex = 0,
                    findMatchCount = 0,
                    favicon = scaledFavicon ?: it.favicon,
                )
            }
            clearTabSniffedMedia(tabId)
            clearDevToolsNetwork(tabId)
            if (isRealPage) {
                callbacks.onTabPageStarted(tabId, currentUrl)
            }
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                if (existingTab.isDesktopUa) {
                    view.evaluateJavascript(DesktopMode.DOCUMENT_START_SCRIPT, null)
                }
                view.evaluateJavascript(pageGestures(), null)
                pluginHost.collectDocumentStartJs()?.let { js ->
                    view.evaluateJavascript(js, null)
                }
            }
        }

        override fun onPageCommitVisible(view: WebView, url: String?) {
            val pooled = liveWebViews[tabId] ?: return
            if (pooled.webView !== view) return
            val existing = _tabs.value.firstOrNull { it.id == tabId } ?: return
            if (existing.isHome) return
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                if (existing.isDesktopUa) {
                    view.evaluateJavascript(DesktopMode.DOCUMENT_START_SCRIPT, null)
                }
                view.evaluateJavascript(pageGestures(), null)
            }
            if (pooled.pendingOverviewReset) {
                // WebView.zoomBy requires zoomFactor strictly greater than 0.01f.
                view.zoomBy(0.02f)
            }
            if (view.visibility == View.INVISIBLE) {
                view.visibility = View.VISIBLE
            }
        }

        override fun onPageFinished(view: WebView, url: String?) {
            val pooled = liveWebViews[tabId] ?: return
            if (pooled.webView !== view) return
            val existing = _tabs.value.firstOrNull { it.id == tabId } ?: return
            if (existing.isHome && !existing.isPendingWindow) return
            val finishedUrl = url ?: view.url.orEmpty()
            pooled.pendingPosition?.let { position ->
                pooled.pendingPosition = null
                if (finishedUrl == position.url && view.url == position.url && view.scrollX == 0 && view.scrollY == 0) {
                    view.scrollTo(position.x, position.y)
                }
            }
            val finishedTitle = view.title.orEmpty()
            if (pooled.pendingOverviewReset) {
                pooled.pendingOverviewReset = false
                view.post {
                    if (liveWebViews[tabId]?.webView === view) {
                        // WebView.zoomBy requires zoomFactor strictly greater than 0.01f.
                        view.zoomBy(0.02f)
                    }
                }
            }
            val isRealPage = finishedUrl.isNotBlank() && finishedUrl != "about:blank"
            val result = if (isRealPage) {
                pooled.mirror.onWebHistoryCommitted(
                    tabHistory = existing.history,
                    snapshot = view.historySnapshot(),
                    committedUrl = finishedUrl,
                    title = finishedTitle,
                    allowPendingHome = existing.isPendingWindow,
                )
            } else {
                WebCommitResult(existing.history, revealIfHidden = false)
            }
            val committed = result.history
            if (isRealPage && !committed.isHome && view.visibility == View.INVISIBLE) {
                view.visibility = View.VISIBLE
            }
            updateTab(tabId) {
                if (it.isHome && !it.isPendingWindow) it else it.copy(
                    url = committed.url.ifBlank { finishedUrl.ifBlank { it.url } },
                    title = if (isRealPage) committed.title.ifBlank { finishedTitle.ifBlank { it.title } } else it.title,
                    isHome = if (isRealPage) false else it.isHome,
                    isPendingWindow = if (isRealPage) false else it.isPendingWindow,
                    history = committed,
                    isLoading = false,
                    progress = 100,
                )
            }
            if (isRealPage && !existing.isIncognito) {
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                    passwords.configure(view)
                }
                recordPageVisit(tabId, finishedUrl, finishedTitle)
            }
            pluginHost.collectDocumentEndJs()?.let { js ->
                view.evaluateJavascript(js, null)
            }
            userscriptBridge?.onDocumentEnd(tabId, view, finishedUrl)
        }
    }

    private fun createWebChromeClient(tabId: String): WebChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            if (liveWebViews[tabId]?.webView !== view) return
            updateTab(tabId) {
                if (it.isHome) it else it.copy(
                    progress = newProgress,
                    isLoading = newProgress < 100,
                )
            }
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            if (liveWebViews[tabId]?.webView !== view) return
            val cleanTitle = title.orEmpty()
            val currentUrl = view.url.orEmpty()
            val tab = _tabs.value.firstOrNull { it.id == tabId } ?: return
            if (tab.isHome) return
            updateTab(tabId) {
                if (it.isHome) it else {
                    val nextHistory = if (currentUrl.isBlank() || currentUrl == it.history.url) {
                        it.history.updateCurrentTitle(cleanTitle)
                    } else {
                        it.history
                    }
                    it.copy(title = cleanTitle, history = nextHistory)
                }
            }
            if (!tab.isIncognito &&
                currentUrl.isNotBlank() &&
                currentUrl != "about:blank" &&
                cleanTitle.isNotBlank()
            ) {
                recordPageVisit(tabId, currentUrl, cleanTitle)
            }
        }

        override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
            if (liveWebViews[tabId]?.webView !== view) return
            val tab = _tabs.value.firstOrNull { it.id == tabId } ?: return
            if (tab.isHome || icon == null) return
            val scaled = downsampleFavicon(icon)
            updateTab(tabId) { if (it.isHome) it else it.copy(favicon = scaled) }
        }

        override fun onCreateWindow(
            view: WebView,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message?,
        ): Boolean {
            val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
            val parentTab = _tabs.value.firstOrNull { it.id == tabId } ?: return false
            val newTabId = createTab(
                url = null,
                isIncognito = parentTab.isIncognito,
                groupName = parentTab.group.name,
                switchTo = true,
                isDesktopUa = parentTab.isDesktopUa,
            )
            updateTab(newTabId) { it.copy(isHome = false, isPendingWindow = true, isLoading = true, openerTabId = tabId) }
            val pooled = getOrCreatePooledWebView(newTabId, parentTab.isIncognito, autoLoadCurrent = false)
            pooled.mirror.onAppLoadUrl(0, "")
            val newWebView = pooled.webView
            if (newTabId == _activeTabId.value) {
                newWebView.onResume()
                callbacks.onAttachWebViewToTab(newTabId, newWebView)
            }
            transport.webView = newWebView
            resultMsg.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView?) {
            val targetId = liveWebViews.entries.firstOrNull { it.value.webView === window }?.key ?: return
            closeTab(targetId)
        }

        override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
            if (view != null && callback != null) {
                callbacks.onShowCustomFullscreenView(view, callback)
            }
        }

        override fun onHideCustomView() {
            callbacks.onHideCustomFullscreenView()
        }

        override fun onShowFileChooser(
            webView: WebView?,
            filePathCallback: ValueCallback<Array<Uri>>?,
            fileChooserParams: FileChooserParams?,
        ): Boolean {
            callbacks.onFileChooserRequest(filePathCallback, fileChooserParams)
            return true
        }

        override fun onJsAlert(
            view: WebView?,
            url: String?,
            message: String?,
            result: JsResult?,
        ): Boolean {
            if (result == null) return false
            dispatchJsDialog(
                tabId = tabId,
                type = WebJsDialogType.Alert,
                url = url.orEmpty(),
                message = message.orEmpty(),
                defaultValue = "",
                result = result,
            )
            return true
        }

        override fun onJsConfirm(
            view: WebView?,
            url: String?,
            message: String?,
            result: JsResult?,
        ): Boolean {
            if (result == null) return false
            dispatchJsDialog(
                tabId = tabId,
                type = WebJsDialogType.Confirm,
                url = url.orEmpty(),
                message = message.orEmpty(),
                defaultValue = "",
                result = result,
            )
            return true
        }

        override fun onJsPrompt(
            view: WebView?,
            url: String?,
            message: String?,
            defaultValue: String?,
            result: JsPromptResult?,
        ): Boolean {
            if (result == null) return false
            dispatchJsDialog(
                tabId = tabId,
                type = WebJsDialogType.Prompt,
                url = url.orEmpty(),
                message = message.orEmpty(),
                defaultValue = defaultValue.orEmpty(),
                result = result,
            )
            return true
        }

        override fun onPermissionRequest(request: PermissionRequest?) {
            if (request == null) return
            val safeResources = request.resources.filter {
                it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
            }
            if (safeResources.isNotEmpty() && safeResources.size == request.resources.size) {
                request.grant(safeResources.toTypedArray())
            } else {
                request.deny()
            }
        }
    }

    private fun dispatchJsDialog(
        tabId: String,
        type: WebJsDialogType,
        url: String,
        message: String,
        defaultValue: String,
        result: JsResult,
    ) {
        // JsResult must be answered at most once to avoid renderer deadlock.
        val settled = AtomicBoolean(false)
        callbacks.onJsDialogRequest(
            WebJsDialogRequest(
                tabId = tabId,
                type = type,
                url = url,
                message = message,
                defaultValue = defaultValue,
                onConfirm = { input ->
                    if (settled.compareAndSet(false, true)) {
                        if (result is JsPromptResult) {
                            result.confirm(input.orEmpty())
                        } else {
                            result.confirm()
                        }
                    }
                },
                onCancel = {
                    if (settled.compareAndSet(false, true)) {
                        result.cancel()
                    }
                },
            ),
        )
    }

    private fun pageGestures() = "window.__yuukaRefreshEnabled = $webPullToRefresh;\n" + PAGE_GESTURES

    private fun syncDocumentStartScripts(pooled: PooledWebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        pooled.scriptHandlers.forEach { handler ->
            runCatching { handler.remove() }
        }
        pooled.scriptHandlers.clear()
        fun install(js: String, origins: Set<String> = ALL_ORIGINS) {
            runCatching {
                WebViewCompat.addDocumentStartJavaScript(pooled.webView, js, origins)
            }.getOrNull()?.let { pooled.scriptHandlers += it }
        }
        val isDesktop = _tabs.value.firstOrNull { it.id == pooled.tabId }?.isDesktopUa == true
        if (isDesktop) install(DesktopMode.DOCUMENT_START_SCRIPT)
        install(pageGestures())
        if (!pooled.isIncognito) {
            passwords.formScript()?.let { install(it) }
            for (grant in passwords.allowedLan) {
                val origins = if (':' in grant) setOf(grant) else ALL_ORIGINS
                passwords.formScript(grant)?.let { install(it, origins) }
            }
        }
        for ((_, js) in pluginHost.collectDocumentStartScripts()) install(js)
    }

    private fun rebalanceTabs(limit: Int = memoryPolicy.capacity) {
        val plan = memoryPolicy.plan(liveWebViews.keys, _activeTabId.value, limit)
        for ((id, tier) in plan) {
            val pooled = liveWebViews[id] ?: continue
            when (tier) {
                TabResidency.Active, TabResidency.Hot -> Unit
                TabResidency.Warm -> {
                    pooled.imagePreviews.clear()
                    transitionFrames.remove(id)
                }
                TabResidency.Sleeping -> {
                    transitionFrames.remove(id)
                    liveWebViews.remove(id)
                    pooled.saveState()?.let { savedWebViewBundles[id] = it }
                    destroyPooledWebView(pooled)
                }
            }
        }
        surfaceTrim?.cancel()
        val candidates = memoryPolicy.pagesToDetach(liveWebViews.keys, _activeTabId.value)
        if (candidates.isEmpty()) return
        surfaceTrim = scope.launch {
            delay(10_000)
            for (id in candidates) {
                val view = liveWebViews[id]?.webView ?: continue
                if (id == _activeTabId.value || view.isShown) continue
                val parent = view.parent as? android.view.ViewGroup ?: continue
                parent.removeView(view)
                delay(150)
            }
        }
    }

    private fun destroyPooledWebView(pooled: PooledWebView) {
        pooled.imagePreviews.clear()
        lastVisitedByTab.remove(pooled.tabId)
        userscriptBridge?.detachFromWebView(pooled.tabId, pooled.webView)
        passwords.detach(pooled.webView)
        pooled.scriptHandlers.forEach { handler -> runCatching { handler.remove() } }
        pooled.scriptHandlers.clear()
        (pooled.webView.parent as? android.view.ViewGroup)?.removeView(pooled.webView)
        pooled.webView.apply {
            stopLoading()
            onPause()
            removeJavascriptInterface(JS_BRIDGE_NAME)
            setDownloadListener(null)
            setOnLongClickListener(null)
            setFindListener(null)
            loadUrl("about:blank")
            removeAllViews()
            destroy()
        }
    }

    private fun cleanupIncognitoProfile() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return
        runCatching {
            val store = ProfileStore.getInstance()
            val profile = store.getProfile(INCOGNITO_PROFILE_NAME)
            profile?.cookieManager?.removeAllCookies(null)
            profile?.webStorage?.deleteAllData()
            store.deleteProfile(INCOGNITO_PROFILE_NAME)
        }
    }

    private fun targetProfileName(isIncognito: Boolean): String? = when {
        isIncognito -> INCOGNITO_PROFILE_NAME
        activeAccountId != AccountIds.DEFAULT -> "$ACCOUNT_PROFILE_PREFIX$activeAccountId"
        else -> null
    }

    internal fun activeCookieManager(isIncognito: Boolean = false): CookieManager {
        val profileName = targetProfileName(isIncognito)
        if (profileName != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            val cm = runCatching {
                ProfileStore.getInstance().getOrCreateProfile(profileName).cookieManager
            }.getOrNull()
            if (cm != null) return cm
        }
        return CookieManager.getInstance()
    }

    private fun activeWebStorage(isIncognito: Boolean = false): android.webkit.WebStorage {
        val profileName = targetProfileName(isIncognito)
        if (profileName != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            val ws = runCatching {
                ProfileStore.getInstance().getOrCreateProfile(profileName).webStorage
            }.getOrNull()
            if (ws != null) return ws
        }
        return android.webkit.WebStorage.getInstance()
    }

    private fun applyUserAgent(settings: WebSettings, isDesktop: Boolean) {
        val systemUa = defaultMobileUserAgent ?: settings.userAgentString
        val ua = DesktopMode.resolveUserAgent(systemUa, isDesktop, customUserAgent)
        if (settings.userAgentString != ua) settings.userAgentString = ua
        if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
            if (isDesktop) {
                val metadata = DesktopMode.buildDesktopMetadata(systemUa, defaultMobileUserAgentMetadata)
                runCatching { WebSettingsCompat.setUserAgentMetadata(settings, metadata) }
            } else {
                // webkit:1.13.0 dereferences metadata unconditionally, so never pass null here.
                defaultMobileUserAgentMetadata?.let { meta ->
                    runCatching { WebSettingsCompat.setUserAgentMetadata(settings, meta) }
                }
            }
        }
    }

    private fun captureThumbnail(tabId: String, webView: WebView) {
        val width = webView.width
        val height = webView.height
        val tab = _tabs.value.firstOrNull { it.id == tabId } ?: return
        if (tab.isHome || !webView.isShown || width <= 0 || height <= 0) return
        val sequence = ++captureSequence
        val scale = minOf(1f, 720f / width, 1584f / height)
        val targetW = (width * scale).toInt().coerceAtLeast(1)
        val targetH = (height * scale).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.RGB_565)
        val (x, y) = IntArray(2).also(webView::getLocationInWindow)
        try {
            val request = PixelCopy.Request.Builder.ofWindow(webView)
                .setSourceRect(Rect(x, y, x + width, y + height))
                .setDestinationBitmap(bitmap)
                .build()
            PixelCopy.request(request, context.mainExecutor) { result ->
                if (sequence != captureSequence || result.status != PixelCopy.SUCCESS || liveWebViews[tabId]?.webView !== webView) {
                    bitmap.recycle()
                    return@request
                }
                val first = bitmap.getPixel(0, 0)
                val hasContent = (1..4).any { py ->
                    (1..4).any { px -> bitmap.getPixel(targetW * px / 5, targetH * py / 5) != first }
                }
                val currentTab = _tabs.value.firstOrNull { it.id == tabId }
                if (!hasContent || currentTab == null || currentTab.isHome || currentTab.url != tab.url) {
                    bitmap.recycle()
                    return@request
                }
                transitionFrames.put(tabId, bitmap)
                scope.launch {
                    val thumbnail = withContext(Dispatchers.Default) {
                        val ratio = minOf(1f, 240f / targetW, 480f / targetH)
                        Bitmap.createScaledBitmap(
                            bitmap, (targetW * ratio).toInt().coerceAtLeast(1), (targetH * ratio).toInt().coerceAtLeast(1), true,
                        )
                    }
                    if (sequence == captureSequence && transitionFrames.get(tabId) === bitmap) putThumbnail(tabId, thumbnail)
                }
            }
        } catch (_: IllegalArgumentException) {
            bitmap.recycle()
        }
    }

    private fun downsampleFavicon(icon: Bitmap): Bitmap {
        val maxSide = maxOf(icon.width, icon.height)
        if (maxSide <= MAX_FAVICON_PX) return icon
        val scale = MAX_FAVICON_PX.toFloat() / maxSide
        return Bitmap.createScaledBitmap(
            icon,
            (icon.width * scale).toInt().coerceAtLeast(1),
            (icon.height * scale).toInt().coerceAtLeast(1),
            true,
        )
    }

    private fun recordSniffedMedia(candidate: SniffedMediaCandidate) {
        if (!pluginHost.isEnabled(PluginIds.MEDIA_SNIFFER)) return
        val item = SniffedMediaItem(
            url = candidate.url,
            mimeType = candidate.mimeType,
            title = candidate.title,
            kind = candidate.kind,
            posterUrl = candidate.posterUrl,
            width = candidate.width,
            height = candidate.height,
            durationSec = candidate.durationSec,
            referer = candidate.referer,
        )
        var newCount = 0
        _sniffedMediaByTab.update { current ->
            val existing = current[candidate.tabId].orEmpty()
            val matchIndex = existing.indexOfFirst { it.url == item.url }
            if (matchIndex >= 0) {
                val prev = existing[matchIndex]
                val betterTitle = if (item.title.isNotBlank() && item.title != item.url && (prev.title.isBlank() || prev.title == prev.url)) {
                    item.title
                } else prev.title
                val merged = prev.copy(
                    title = betterTitle,
                    mimeType = if (prev.mimeType.endsWith("/*") && !item.mimeType.endsWith("/*")) item.mimeType else prev.mimeType,
                    posterUrl = prev.posterUrl.ifBlank { item.posterUrl },
                    width = if (prev.width > 0) prev.width else item.width,
                    height = if (prev.height > 0) prev.height else item.height,
                    durationSec = if (prev.durationSec > 0) prev.durationSec else item.durationSec,
                    referer = prev.referer.ifBlank { item.referer },
                )
                newCount = existing.size
                if (merged == prev) return@update current
                val copy = existing.toMutableList()
                copy[matchIndex] = merged
                return@update current + (candidate.tabId to copy)
            }
            val updated = (existing + item).takeLast(MAX_SNIFFED_MEDIA_PER_TAB)
            newCount = updated.size
            current + (candidate.tabId to updated)
        }
        updateTab(candidate.tabId) { it.copy(sniffedMediaCount = newCount) }
    }

    private fun recordDevToolsNetwork(entry: DevToolsNetworkEntry) {
        if (!pluginHost.isEnabled(PluginIds.DEVTOOLS)) return
        _devtoolsNetworkByTab.update { current ->
            val existing = current[entry.tabId].orEmpty()
            val updated = if (entry.status != null) {
                val matchIndex = existing.indexOfLast {
                    it.status == null && it.url == entry.url && it.method.equals(entry.method, ignoreCase = true)
                }
                if (matchIndex >= 0) {
                    existing.toMutableList().apply { this[matchIndex] = entry }
                } else {
                    (existing + entry).takeLast(MAX_DEVTOOLS_NETWORK)
                }
            } else {
                val dupRecent = existing.takeLast(8).any {
                    it.status == null && it.url == entry.url && it.method.equals(entry.method, ignoreCase = true)
                }
                if (dupRecent) return@update current
                (existing + entry).takeLast(MAX_DEVTOOLS_NETWORK)
            }
            current + (entry.tabId to updated)
        }
    }

    private val lastVisitedByTab = HashMap<String, Pair<String, String>>()

    private fun recordPageVisit(tabId: String, url: String, title: String) {
        val pair = url to title
        if (lastVisitedByTab[tabId] == pair) return
        lastVisitedByTab[tabId] = pair
        callbacks.onPageVisited(url, title)
    }

    private fun appendDevToolsLog(tabId: String, level: String, message: String, source: String) {
        if (!pluginHost.isEnabled(PluginIds.DEVTOOLS)) return
        val entry = ConsoleLogEntry(
            id = UUID.randomUUID().toString(),
            tabId = tabId,
            level = level.ifBlank { "log" },
            message = message,
            source = source,
            timestampMs = System.currentTimeMillis(),
        )
        _devtoolsLogs.update { current ->
            (current + entry).takeLast(MAX_DEVTOOLS_LOGS)
        }
    }

    private fun updateTab(tabId: String, transform: (BrowserTabState) -> BrowserTabState) {
        _tabs.update { current ->
            val idx = current.indexOfFirst { it.id == tabId }
            if (idx < 0) return@update current
            current.toMutableList().apply { this[idx] = transform(this[idx]) }
        }
    }

    private inner class PluginJsBridge(
        private val tabId: String,
    ) {
        @JavascriptInterface
        fun onConsoleLog(level: String?, message: String?, source: String?) {
            if (!pluginHost.isEnabled(PluginIds.DEVTOOLS)) return
            val msg = message ?: return
            mainHandler.post {
                appendDevToolsLog(tabId, level.orEmpty(), msg, source.orEmpty())
            }
        }

        @JavascriptInterface
        fun onMediaSniffed(url: String?, mimeType: String?, title: String?) {
            onMediaSniffedEx(url, mimeType, title, "video", "", 0, 0, 0)
        }

        @JavascriptInterface
        fun onMediaSniffedEx(
            url: String?,
            mimeType: String?,
            title: String?,
            kind: String?,
            posterUrl: String?,
            width: Int,
            height: Int,
            durationSec: Int,
        ) {
            if (!pluginHost.isEnabled(PluginIds.MEDIA_SNIFFER)) return
            val cleanUrl = url?.trim()?.takeIf {
                it.startsWith("http", ignoreCase = true) || it.startsWith("data:image/", ignoreCase = true)
            } ?: return
            val parsedKind = when (kind?.lowercase(Locale.US)) {
                "image" -> SniffedMediaKind.Image
                "audio" -> SniffedMediaKind.Audio
                else -> SniffedMediaKind.Video
            }
            val defaultMime = when (parsedKind) {
                SniffedMediaKind.Image -> "image/*"
                SniffedMediaKind.Audio -> "audio/*"
                SniffedMediaKind.Video -> "video/*"
            }
            val cleanMime = mimeType?.takeIf { it.isNotBlank() } ?: defaultMime
            val cleanTitle = title?.takeIf { it.isNotBlank() } ?: cleanUrl.substringBefore('?').substringAfterLast('/').ifBlank { cleanUrl }
            recordSniffedMedia(
                SniffedMediaCandidate(
                    tabId = tabId,
                    url = cleanUrl,
                    mimeType = cleanMime,
                    title = cleanTitle,
                    kind = parsedKind,
                    posterUrl = posterUrl?.trim().orEmpty(),
                    width = width.coerceAtLeast(0),
                    height = height.coerceAtLeast(0),
                    durationSec = durationSec.coerceAtLeast(0),
                ),
            )
        }

        @JavascriptInterface
        fun onNetworkEvent(json: String?) {
            if (!pluginHost.isEnabled(PluginIds.DEVTOOLS)) return
            val raw = json?.takeIf { it.isNotBlank() } ?: return
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return
            val url = obj.optString("url").takeIf { it.isNotBlank() } ?: return
            recordDevToolsNetwork(
                DevToolsNetworkEntry(
                    id = UUID.randomUUID().toString(),
                    tabId = tabId,
                    method = obj.optString("method", "GET").ifBlank { "GET" },
                    url = url,
                    resourceType = obj.optString("type", "fetch").ifBlank { "fetch" },
                    status = if (obj.has("status") && !obj.isNull("status")) obj.optInt("status") else null,
                    durationMs = if (obj.has("durationMs") && !obj.isNull("durationMs")) obj.optLong("durationMs") else null,
                    contentType = obj.optString("contentType", ""),
                    requestBody = obj.optString("requestBody", ""),
                    responsePreview = obj.optString("responsePreview", ""),
                    inPageId = obj.optString("netId", ""),
                ),
            )
        }

        @JavascriptInterface
        fun onElementPicked(json: String?) {
            if (!pluginHost.isEnabled(PluginIds.DEVTOOLS)) return
            val raw = json?.takeIf { it.isNotBlank() } ?: return
            mainHandler.post {
                _pickedElement.value = PickedElementEvent(
                    nonce = pickedElementNonce.incrementAndGet(),
                    tabId = tabId,
                    payloadJson = raw,
                )
            }
        }

        @JavascriptInterface
        fun onAiEvalResult(token: String?, json: String?) {
            if (token.isNullOrBlank()) return
            pendingAiEvals.remove(token)?.complete(
                json?.takeIf { it.isNotBlank() }
                    ?: JSONObject().put("ok", false).put("value", "Empty evaluation result").toString(),
            )
        }
    }

    companion object {
        private const val INCOGNITO_PROFILE_NAME = "yuuka-incognito"
        private const val ACCOUNT_PROFILE_PREFIX = "yuuka-acc-"
        private const val JS_BRIDGE_NAME = "__YuukaPluginBridge"
        private const val MAX_CLOSED_STACK = 20
        private const val MAX_CLOSED_BUNDLES = 5
        private const val MAX_SAVED_BUNDLES = 10
        private const val MAX_FAVICON_PX = 64
        private const val MAX_DEVTOOLS_LOGS = 200
        private const val MAX_DEVTOOLS_NETWORK = 150
        private const val MAX_SNIFFED_MEDIA_PER_TAB = 160
        private val DESKTOP_TOGGLE_HEADERS = mapOf("Cache-Control" to "no-cache")

        private val LINK_HIT_TYPES = setOf(
            WebView.HitTestResult.SRC_ANCHOR_TYPE, WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE,
            WebView.HitTestResult.IMAGE_TYPE, WebView.HitTestResult.EMAIL_TYPE, WebView.HitTestResult.PHONE_TYPE,
        )

        private val PAGE_GESTURES = """
            (() => {
                if (window !== top || window.__yuukaCanRefresh) return;
                let down, menu, button;
                let start, startTop, moveTime, end, pull;
                const observe = { capture: true, passive: true };
                const contentMoved = () => start.target.getBoundingClientRect().top > startTop + 1;
                const refreshContainer = /(?:^|[-_\s])pull[-_]?(?:(?:to|down)[-_]?)?refresh(?:$|[-_\s])/i;
                const ownsPull = node => {
                    if (!(node instanceof Element)) return false;
                    if (node.scrollTop > 0 || node.matches('video, canvas, textarea, [contenteditable="true"]')) return true;
                    if (refreshContainer.test(node.localName) || refreshContainer.test(node.className) ||
                        refreshContainer.test(node.id)) return true;
                    const style = getComputedStyle(node);
                    if (/^(none|pan-x)$/.test(style.touchAction)) return true;
                    const root = node === document.scrollingElement || node === document.documentElement ||
                        node === document.body;
                    const scrollable = /^(auto|scroll)$/.test(style.overflowY) && node.scrollHeight > node.clientHeight;
                    return (root || scrollable) && /^(none|contain)$/.test(style.overscrollBehaviorY);
                };
                const onMove = event => {
                    if (pull === 'blocked' || !start) return;
                    if (event.defaultPrevented || start.defaultPrevented || down?.defaultPrevented ||
                        event.touches.length !== 1 || !window.__yuukaRefreshEnabled || contentMoved()) {
                        pull = 'blocked';
                        return;
                    }
                    if (pull === 'pending') {
                        const first = start.touches[0], point = event.touches[0];
                        if (point.clientY - first.clientY <= Math.abs(point.clientX - first.clientX) * 1.5 ||
                            event.composedPath().some(ownsPull)) {
                            pull = 'blocked';
                            return;
                        }
                        // Sites may translate their feed in the next frame without cancelling touchmove.
                        pull = 'checking';
                        const origin = start;
                        requestAnimationFrame(() => {
                            if (start === origin && pull === 'checking') pull = contentMoved() ? 'blocked' : 'dragging';
                        });
                    }
                    moveTime = event.timeStamp;
                    if (event.cancelable) event.preventDefault();
                };
                window.addEventListener('touchstart', event => {
                    start = event;
                    end = null;
                    pull = 'blocked';
                    if (!window.__yuukaRefreshEnabled || !event.isTrusted || event.touches.length !== 1 ||
                        !(event.target instanceof Element) || window.scrollY > 0 ||
                        event.composedPath().some(node => node.scrollTop > 0) ||
                        /(^|[.])(x|twitter)[.]com$/.test(location.hostname)) return;
                    pull = 'pending';
                    startTop = event.target.getBoundingClientRect().top;
                    window.addEventListener('touchmove', onMove, { passive: false });
                }, observe);
                window.addEventListener('touchend', event => {
                    if (start && (pull === 'checking' || pull === 'dragging') && contentMoved()) pull = 'blocked';
                    end = event;
                    window.removeEventListener('touchmove', onMove);
                }, observe);
                window.addEventListener('touchcancel', () => {
                    pull = 'blocked';
                    window.removeEventListener('touchmove', onMove);
                }, observe);
                window.__yuukaCanRefresh = (released, elapsed) => {
                    if (!start || (!released && end)) return null;
                    if (pull === 'blocked' || window.scrollY > 0 || down?.defaultPrevented ||
                        start.defaultPrevented || end?.defaultPrevented) return false;
                    if (pull === 'checking' || (released && !end)) return null;
                    if (pull === 'dragging' && contentMoved()) {
                        pull = 'blocked';
                        return false;
                    }
                    if (released) {
                        start = end = null;
                        return pull === 'dragging';
                    }
                    if (pull !== 'dragging' || moveTime - start.timeStamp + 1 < elapsed) return null;
                    return true;
                };
                window.addEventListener('pointerdown', event => {
                    down = event;
                    start = end = null;
                    menu = null;
                    button = event.composedPath().some(node =>
                        node.matches?.('button, [role="button"], input[type="button"], input[type="submit"]'));
                }, true);
                window.addEventListener('contextmenu', event => {
                    menu = event;
                    if (button || down?.defaultPrevented) event.preventDefault();
                }, true);
                window.__yuukaPageLongPress = () =>
                    !!(button || down?.defaultPrevented || menu?.defaultPrevented);
                if (/(^|[.])(greasyfork|sleazyfork)[.]org$/.test(location.hostname)) {
                    window.addEventListener('click', event => {
                        const link = event.target.closest?.('a.install-link[href]');
                        if (!event.isTrusted || !link || !/[.]user[.]js$/i.test(link.pathname)
                            || !/^https?:$/.test(link.protocol)) return;
                        event.preventDefault();
                        event.stopImmediatePropagation();
                        location.assign(link.href);
                    }, true);
                }
            })();
        """.trimIndent()

        private val ALL_ORIGINS = setOf("*")
        private val INTERNAL_WEB_SCHEMES = setOf("http", "https", "about", "data", "blob", "javascript", "file")

        fun isUserscriptInstallUrl(url: String): Boolean {
            val trimmed = url.trim()
            if (!trimmed.startsWith("http://", ignoreCase = true) &&
                !trimmed.startsWith("https://", ignoreCase = true)
            ) {
                return false
            }
            val withoutFragment = trimmed.substringBefore('#')
            val pathPart = withoutFragment.substringBefore('?').lowercase(Locale.US)
            if (pathPart.endsWith(".user.js")) return true
            val host = runCatching { Uri.parse(trimmed).host?.lowercase(Locale.US) }.getOrNull().orEmpty()
            val isScriptRepoHost = host == "greasyfork.org" ||
                host.endsWith(".greasyfork.org") ||
                host == "sleazyfork.org" ||
                host.endsWith(".sleazyfork.org") ||
                host == "openuserjs.org"
            return isScriptRepoHost && withoutFragment.lowercase(Locale.US).contains(".user.js")
        }

        fun resolveInputToUrl(
            input: String,
            searchTemplate: String = SearchEngine.Google.searchUrlTemplate,
        ): String {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return ""
            val lower = trimmed.lowercase(Locale.US)
            if (lower.startsWith("http://") ||
                lower.startsWith("https://") ||
                lower.startsWith("about:") ||
                lower.startsWith("data:") ||
                lower.startsWith("file:") ||
                lower.startsWith("javascript:")
            ) {
                return trimmed
            }
            val hasNoSpaces = !trimmed.any(Char::isWhitespace)
            val looksLikeHost = hasNoSpaces && (
                trimmed.startsWith("localhost", ignoreCase = true) ||
                    ('.' in trimmed && !trimmed.startsWith('.') && !trimmed.endsWith('.'))
                )
            if (looksLikeHost) {
                val scheme = if (lower.startsWith("localhost") ||
                    lower.startsWith("127.") ||
                    lower.startsWith("192.168.") ||
                    lower.startsWith("10.")
                ) {
                    "http"
                } else {
                    "https"
                }
                return "$scheme://$trimmed"
            }
            val encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8.name())
            return searchTemplate.replace("%s", encoded)
        }
    }
}
