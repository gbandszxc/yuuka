package com.github.gbandszxc.yuuka.ai

import android.graphics.Bitmap
import com.github.gbandszxc.yuuka.browser.BrowserTabManager
import com.github.gbandszxc.yuuka.browser.DevToolsNetworkEntry
import com.github.gbandszxc.yuuka.plugin.ConsoleLogEntry
import com.github.gbandszxc.yuuka.plugin.PluginHost
import com.github.gbandszxc.yuuka.userscript.UserscriptMetadata

interface WebPageBridge {
    val tabId: String
    fun tabUrl(): String
    fun tabTitle(): String
    fun consoleLogs(): List<ConsoleLogEntry>
    fun networkEntries(): List<DevToolsNetworkEntry>
    fun inPageNetworkId(entryId: String): String? = null
    fun enabledPluginIds(): Set<String>
    fun matchedUserscriptNames(url: String): List<String>
    fun cookiesForUrl(url: String): List<Pair<String, String>>
    suspend fun evaluateJs(script: String): String?
    suspend fun evaluateAsync(code: String, timeoutMs: Long): String
    suspend fun captureViewportBitmap(maxEdge: Int = SessionImageStore.MAX_EDGE_PX): Bitmap? = null
    suspend fun fetchPageImageBytes(url: String): Pair<ByteArray, String?>? = null
    suspend fun resolveBlobImageDataUrl(
        blobUrl: String,
        maxEdge: Int = SessionImageStore.MAX_EDGE_PX,
    ): String? = null
    suspend fun runUserscriptPreview(
        metadata: UserscriptMetadata,
        sourceCode: String,
        verifyJs: String? = null,
        timeoutMs: Long = 8_000L,
    ): String = """{"ok":false,"error":"Preview unavailable"}"""
    suspend fun revertUserscriptPreview(): String = """{"reverted":false}"""
}

fun browserTabPageBridge(
    tabId: String,
    tabManager: BrowserTabManager,
    pluginHost: PluginHost,
    matchedUserscriptNamesProvider: (String) -> List<String>,
): WebPageBridge = object : WebPageBridge {
    override val tabId: String = tabId

    override fun tabUrl(): String =
        tabManager.tabs.value.firstOrNull { it.id == tabId }?.url.orEmpty()

    override fun tabTitle(): String =
        tabManager.tabs.value.firstOrNull { it.id == tabId }?.title.orEmpty()

    override fun consoleLogs(): List<ConsoleLogEntry> = tabManager.devtoolsLogs.value

    override fun networkEntries(): List<DevToolsNetworkEntry> =
        tabManager.devtoolsNetworkByTab.value[tabId].orEmpty()

    override fun inPageNetworkId(entryId: String): String? =
        tabManager.devtoolsNetworkByTab.value[tabId]
            ?.firstOrNull { it.id == entryId }
            ?.inPageId
            ?.takeIf { it.isNotBlank() }

    override fun enabledPluginIds(): Set<String> =
        pluginHost.states.value.values.filter { it.enabled }.mapTo(LinkedHashSet()) { it.id }

    override fun matchedUserscriptNames(url: String): List<String> =
        matchedUserscriptNamesProvider(url)

    override fun cookiesForUrl(url: String): List<Pair<String, String>> =
        tabManager.cookiesForTabUrl(tabId, url)

    override suspend fun evaluateJs(script: String): String? =
        tabManager.evaluateDevToolsJs(tabId, script)

    override suspend fun evaluateAsync(code: String, timeoutMs: Long): String =
        tabManager.evaluateDevToolsAsync(tabId, code, timeoutMs)

    override suspend fun captureViewportBitmap(maxEdge: Int): Bitmap? =
        tabManager.captureWebViewBitmap(tabId, maxEdge)

    override suspend fun fetchPageImageBytes(url: String): Pair<ByteArray, String?>? =
        tabManager.fetchTabImageBytes(tabId, url)

    override suspend fun resolveBlobImageDataUrl(blobUrl: String, maxEdge: Int): String? =
        tabManager.resolveTabBlobImageDataUrl(tabId, blobUrl, maxEdge)

    override suspend fun runUserscriptPreview(
        metadata: UserscriptMetadata,
        sourceCode: String,
        verifyJs: String?,
        timeoutMs: Long,
    ): String = tabManager.runUserscriptPreview(tabId, metadata, sourceCode, verifyJs, timeoutMs)

    override suspend fun revertUserscriptPreview(): String =
        tabManager.revertUserscriptPreview(tabId)
}
