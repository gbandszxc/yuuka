package com.github.gbandszxc.yuuka.browser

import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.view.View
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import com.github.gbandszxc.yuuka.data.repository.SiteSettings
import com.github.gbandszxc.yuuka.data.db.SessionTabEntity

data class TabGroup(val isIncognito: Boolean, val name: String = "")

data class TabLayoutSnapshot(val entries: List<Pair<String, TabGroup>>)

data class BrowserTabState(
    val id: String,
    val url: String = "",
    val title: String = "",
    val isHome: Boolean = true,
    val group: TabGroup = TabGroup(false),
    val privateSites: Map<String, SiteSettings> = emptyMap(),
    val progress: Int = 0,
    val isLoading: Boolean = false,
    val history: TabHistory = TabHistory.of(url, title, isHome),
    val isPendingWindow: Boolean = false,
    val openerTabId: String? = null,
    val isDesktopUa: Boolean = false,
    val favicon: Bitmap? = null,
    val blockedAdsCount: Int = 0,
    val sniffedMediaCount: Int = 0,
    val findMatchIndex: Int = 0,
    val findMatchCount: Int = 0,
) {
    val isIncognito get() = group.isIncognito
    val canGoBack get() = history.canGoBack
    val canGoForward get() = history.canGoForward

    fun hasOpener(tabs: List<BrowserTabState>) =
        openerTabId != null && tabs.any { it.id == openerTabId && it.group == group }
}

internal fun List<BrowserTabState>.regularSession(selectedId: String?): List<SessionTabEntity> {
    val regular = filterNot { it.isIncognito }
    val ids = regular.mapTo(mutableSetOf()) { it.id }
    val selected = selectedId?.takeIf { it in ids } ?: regular.lastOrNull()?.id
    return regular.mapIndexed { index, tab ->
        val effectiveCurrent = if (tab.isHome) TabHistoryEntry.Home else TabHistoryEntry(tab.url, tab.title)
        val synced = if (!tab.isLoading && tab.history.current != effectiveCurrent) {
            tab.history.replaceCurrent(effectiveCurrent)
        } else {
            tab.history
        }
        val history = synced.sanitized()
        val url = history.url
        SessionTabEntity(
            id = tab.id,
            position = index,
            groupName = tab.group.name,
            url = url,
            title = if (url.isEmpty()) "" else history.title,
            desktop = tab.isDesktopUa,
            openerId = tab.openerTabId?.takeIf { it in ids },
            selected = tab.id == selected,
            historyJson = history.encodeJson(),
            historyIndex = history.currentIndex,
        )
    }
}

internal fun SessionTabEntity.restoreTab(): BrowserTabState {
    val history = TabHistory.decodeJson(historyJson, historyIndex, url, title)
    return BrowserTabState(
        id = id,
        group = TabGroup(false, groupName),
        isDesktopUa = desktop,
        openerTabId = openerId,
        isHome = history.isHome,
        url = history.url,
        title = if (history.isHome) "" else history.title,
        history = history,
    )
}

internal fun List<BrowserTabState>.nextTabAfterClosing(index: Int, closing: Set<String> = emptySet()): BrowserTabState? {
    val closed = this[index]
    val candidates = (drop(index + 1) + take(index).asReversed()).filterNot { it.id in closing }
    return candidates.firstOrNull { it.group == closed.group }
        ?: candidates.firstOrNull { it.isIncognito == closed.isIncognito }
        ?: candidates.firstOrNull { !it.isIncognito }
}

internal fun List<BrowserTabState>.reorderGroup(group: TabGroup, orderedTabIds: List<String>): List<BrowserTabState> {
    val indices = mutableListOf<Int>()
    val groupTabs = linkedMapOf<String, BrowserTabState>()
    forEachIndexed { index, tab ->
        if (tab.group == group) {
            indices += index
            groupTabs[tab.id] = tab
        }
    }
    if (indices.size <= 1) return this
    val reordered = buildList(groupTabs.size) {
        for (id in orderedTabIds) {
            groupTabs.remove(id)?.let(::add)
        }
        addAll(groupTabs.values)
    }
    val result = toMutableList()
    var changed = false
    indices.forEachIndexed { pos, index ->
        val next = reordered[pos]
        if (result[index] !== next) {
            result[index] = next
            changed = true
        }
    }
    return if (changed) result else this
}

internal fun List<BrowserTabState>.moveTabsToGroup(tabIds: List<String>, target: TabGroup): List<BrowserTabState> {
    if (tabIds.isEmpty()) return this
    val tabsById = associateBy { it.id }
    val moving = mutableListOf<BrowserTabState>()
    val seen = HashSet<String>()
    for (id in tabIds) {
        if (!seen.add(id)) continue
        val tab = tabsById[id] ?: continue
        if (tab.isIncognito == target.isIncognito) moving += tab
    }
    if (moving.isEmpty() || moving.all { it.group == target }) return this
    val movingIds = moving.mapTo(HashSet()) { it.id }
    val remaining = filterNot { it.id in movingIds }.toMutableList()
    val insertAt = remaining.indexOfLast { it.group == target }.let { if (it >= 0) it + 1 else remaining.size }
    remaining.addAll(insertAt, moving.map { it.copy(group = target) })
    return remaining
}

internal fun List<BrowserTabState>.restoreLayout(snapshot: TabLayoutSnapshot): List<BrowserTabState> {
    val currentById = associateByTo(LinkedHashMap()) { it.id }
    val restored = ArrayList<BrowserTabState>(size)
    for ((id, group) in snapshot.entries) {
        val tab = currentById.remove(id) ?: continue
        restored += if (tab.isIncognito == group.isIncognito) tab.copy(group = group) else tab
    }
    restored.addAll(currentById.values)
    return restored
}

enum class SniffedMediaKind {
    Image,
    Video,
    Audio,
}

data class SniffedMediaItem(
    val url: String,
    val mimeType: String,
    val title: String,
    val detectedAtMs: Long = System.currentTimeMillis(),
    val kind: SniffedMediaKind = SniffedMediaKind.Video,
    val posterUrl: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val durationSec: Int = 0,
    val referer: String = "",
)

data class DevToolsNetworkEntry(
    val id: String,
    val tabId: String,
    val method: String,
    val url: String,
    val resourceType: String,
    val status: Int? = null,
    val durationMs: Long? = null,
    val contentType: String = "",
    val requestBody: String = "",
    val responsePreview: String = "",
    val timestampMs: Long = System.currentTimeMillis(),
    val inPageId: String = "",
)

data class PickedElementEvent(
    val nonce: Long,
    val tabId: String,
    val payloadJson: String,
)

data class WebImageOrigin(
    val boundsInWindow: Rect,
    val aspectRatio: Float,
    val thumbnail: Bitmap?,
    val fullBoundsInWindow: Rect = boundsInWindow,
)

data class WebLinkContextTarget(
    val title: String,
    val linkUrl: String?,
    val imagePreview: WebImagePreview?,
    val hitType: Int,
    val imageOrigin: WebImageOrigin? = null,
)

enum class WebJsDialogType {
    Alert,
    Confirm,
    Prompt,
}

data class WebJsDialogRequest(
    val tabId: String,
    val type: WebJsDialogType,
    val url: String,
    val message: String,
    val defaultValue: String = "",
    val onConfirm: (String?) -> Unit,
    val onCancel: () -> Unit,
)

enum class DownloadStatus {
    Pending,
    Running,
    Paused,
    Completed,
    Failed,
    Cancelled,
}

data class DownloadRecord(
    val id: String,
    val url: String,
    val filename: String,
    val mimeType: String,
    val totalBytes: Long,
    val downloadedBytes: Long,
    val status: DownloadStatus,
    val contentUri: String? = null,
    val errorMessage: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val userAgent: String = "",
    val cookies: String = "",
    val referer: String = "",
    val headersJson: String = "{}",
    val incognito: Boolean = false,
    val accountId: String = "",
    val ranges: DownloadRanges? = null,
) {
    val isActive: Boolean
        get() = status == DownloadStatus.Pending || status == DownloadStatus.Running

    val isUnfinished: Boolean get() = isActive || status == DownloadStatus.Paused

    val canPause: Boolean get() = isActive && (url.startsWith("https://", true) || url.startsWith("http://", true))

    val progress: Float
        get() = when {
            status == DownloadStatus.Completed -> 1f
            totalBytes > 0L -> (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }
}

data class SavedMediaFile(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long,
    val mimeType: String,
)

interface BrowserTabHostCallbacks {
    fun onAttachWebViewToTab(tabId: String, webView: WebView)
    fun onDetachWebViewFromTab(tabId: String, webView: WebView)
    fun onPageVisited(url: String, title: String)
    fun onTabPageStarted(tabId: String, url: String) {}
    fun onRequestDownload(
        incognito: Boolean,
        url: String,
        userAgent: String,
        contentDisposition: String,
        mimeType: String,
        contentLength: Long,
        cookies: String,
        referer: String,
    )
    fun onUserscriptInstallUrlDetected(url: String)
    fun onLinkLongPressed(target: WebLinkContextTarget)
    fun onJsDialogRequest(request: WebJsDialogRequest)
    fun onFileChooserRequest(
        callback: ValueCallback<Array<Uri>>?,
        params: WebChromeClient.FileChooserParams?,
    )
    fun onShowCustomFullscreenView(view: View, callback: WebChromeClient.CustomViewCallback)
    fun onHideCustomFullscreenView()
    fun onBlockedAppLink(url: String)
}

interface DownloadPersistenceSink {
    suspend fun upsertDownload(record: DownloadRecord)
    suspend fun loadDownloads(account: String): List<DownloadRecord>
    suspend fun deleteDownload(id: String, account: String)
}

interface UserscriptWebViewBridge {
    fun attachToWebView(tabId: String, webView: WebView)
    fun detachFromWebView(tabId: String, webView: WebView)
    fun onDocumentEnd(tabId: String, webView: WebView, url: String)
}
