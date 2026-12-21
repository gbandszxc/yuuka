package com.github.gbandszxc.yuuka.browser

import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import com.github.gbandszxc.yuuka.data.repository.SiteSettings
import com.github.gbandszxc.yuuka.data.db.SessionTabEntity
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class TabGroup(val isIncognito: Boolean, val name: String = "")

data class HomeNavigationEntry(
    val url: String,
    val title: String,
    val canGoBack: Boolean,
    val canGoForward: Boolean,
    val isDesktopUa: Boolean,
)

data class BrowserTabState(
    val id: String,
    val url: String = "",
    val title: String = "",
    val isHome: Boolean = true,
    val group: TabGroup = TabGroup(false),
    val privateSites: Map<String, SiteSettings> = emptyMap(),
    val progress: Int = 0,
    val isLoading: Boolean = false,
    val canGoBack: Boolean = false,
    val hasHomeBackTarget: Boolean = false,
    val homeEntry: HomeNavigationEntry? = null,
    val openerTabId: String? = null,
    val canGoForward: Boolean = false,
    val hasHomeForwardTarget: Boolean = false,
    val isDesktopUa: Boolean = false,
    val favicon: Bitmap? = null,
    val blockedAdsCount: Int = 0,
    val sniffedMediaCount: Int = 0,
    val findMatchIndex: Int = 0,
    val findMatchCount: Int = 0,
) {
    val isIncognito get() = group.isIncognito

    fun hasOpener(tabs: List<BrowserTabState>) =
        openerTabId != null && tabs.any { it.id == openerTabId && it.group == group }
}

internal fun List<BrowserTabState>.regularSession(selectedId: String?): List<SessionTabEntity> {
    val regular = filterNot { it.isIncognito }
    val ids = regular.mapTo(mutableSetOf()) { it.id }
    val selected = selectedId?.takeIf { it in ids } ?: regular.lastOrNull()?.id
    return regular.mapIndexed { index, tab ->
        val url = if (tab.isHome) "" else tab.url.sessionUrl()
        SessionTabEntity(
            id = tab.id, position = index, groupName = tab.group.name,
            url = url, title = if (url.isEmpty()) "" else tab.title.take(1024),
            desktop = tab.isDesktopUa, openerId = tab.openerTabId?.takeIf { it in ids },
            selected = tab.id == selected,
            homeEntryUrl = tab.homeEntry?.url.orEmpty(),
            homeEntryTitle = tab.homeEntry?.title.orEmpty(),
            homeEntryCanGoBack = tab.homeEntry?.canGoBack == true,
            homeEntryCanGoForward = tab.homeEntry?.canGoForward == true,
            homeBackTarget = tab.hasHomeBackTarget,
            homeForwardTarget = tab.hasHomeForwardTarget,
        )
    }
}

private fun String.sessionUrl() = toHttpUrlOrNull()
    ?.takeIf { it.username.isEmpty() && it.password.isEmpty() }?.toString().orEmpty()

internal fun SessionTabEntity.restoreTab(): BrowserTabState {
    val address = url.sessionUrl()
    return BrowserTabState(
        id = id, group = TabGroup(false, groupName), isDesktopUa = desktop, openerTabId = openerId,
        isHome = address.isEmpty(), url = address, title = if (address.isEmpty()) "" else title,
        hasHomeBackTarget = homeBackTarget,
        hasHomeForwardTarget = homeForwardTarget,
        homeEntry = homeEntryUrl.sessionUrl().takeIf(String::isNotBlank)?.let {
            HomeNavigationEntry(it, homeEntryTitle, homeEntryCanGoBack, homeEntryCanGoForward, desktop)
        },
    )
}

internal fun List<BrowserTabState>.nextTabAfterClosing(index: Int, closing: Set<String> = emptySet()): BrowserTabState? {
    val closed = this[index]
    val candidates = (drop(index + 1) + take(index).asReversed()).filterNot { it.id in closing }
    return candidates.firstOrNull { it.group == closed.group }
        ?: candidates.firstOrNull { it.isIncognito == closed.isIncognito }
        ?: candidates.firstOrNull { !it.isIncognito }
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
)

data class PickedElementEvent(
    val nonce: Long,
    val tabId: String,
    val payloadJson: String,
)

data class WebLinkContextTarget(
    val title: String,
    val linkUrl: String?,
    val imageUrl: String?,
    val hitType: Int,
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
) {
    val isActive: Boolean
        get() = status == DownloadStatus.Pending || status == DownloadStatus.Running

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
