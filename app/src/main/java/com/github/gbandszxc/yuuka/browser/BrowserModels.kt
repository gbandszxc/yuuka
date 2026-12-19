package com.github.gbandszxc.yuuka.browser

import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import com.github.gbandszxc.yuuka.data.repository.SiteSettings

data class TabGroup(val isIncognito: Boolean, val name: String = "")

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
    val openerTabId: String? = null,
    val canGoForward: Boolean = false,
    val isDesktopUa: Boolean = false,
    val favicon: Bitmap? = null,
    val thumbnail: Bitmap? = null,
    val blockedAdsCount: Int = 0,
    val sniffedMediaCount: Int = 0,
    val findMatchIndex: Int = 0,
    val findMatchCount: Int = 0,
) {
    val isIncognito get() = group.isIncognito

    fun hasOpener(tabs: List<BrowserTabState>) =
        openerTabId != null && tabs.any { it.id == openerTabId && it.group == group }
}

internal fun List<BrowserTabState>.nextTabAfterClosing(index: Int, closing: Set<String> = emptySet()): BrowserTabState? {
    val closed = this[index]
    val candidates = (drop(index + 1) + take(index).asReversed()).filterNot { it.id in closing }
    return candidates.firstOrNull { it.group == closed.group }
        ?: candidates.firstOrNull { it.isIncognito == closed.isIncognito }
        ?: candidates.firstOrNull { !it.isIncognito }
}

data class SniffedMediaItem(
    val url: String,
    val mimeType: String,
    val title: String,
    val detectedAtMs: Long = System.currentTimeMillis(),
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
    suspend fun loadDownloads(): List<DownloadRecord>
    suspend fun deleteDownload(id: String)
}

interface UserscriptWebViewBridge {
    fun attachToWebView(tabId: String, webView: WebView)
    fun detachFromWebView(tabId: String, webView: WebView)
    fun onDocumentStart(tabId: String, webView: WebView, url: String)
    fun onDocumentEnd(tabId: String, webView: WebView, url: String)
}
