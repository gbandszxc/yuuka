package com.github.gbandszxc.yuuka.plugin

import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import com.github.gbandszxc.yuuka.browser.SniffedMediaKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.InputStream

enum class ExternalSchemeDecision {
    Pass,
    Block,
}

data class PluginRuntimeState(
    val id: String,
    val iconKey: String,
    val hasSettings: Boolean,
    val enabled: Boolean,
    val configJson: String = "{}",
)

data class PluginSavedState(
    val id: String,
    val enabled: Boolean,
    val configJson: String = "{}",
)

data class ConsoleLogEntry(
    val id: String,
    val tabId: String,
    val level: String,
    val message: String,
    val source: String,
    val timestampMs: Long,
)

data class ReaderArticle(
    val title: String,
    val byline: String,
    val html: String,
    val text: String,
)

data class SniffedMediaCandidate(
    val tabId: String,
    val url: String,
    val mimeType: String,
    val title: String,
    val kind: SniffedMediaKind = SniffedMediaKind.Video,
    val posterUrl: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val durationSec: Int = 0,
    val referer: String = "",
)

data class DevToolsNetworkCandidate(
    val tabId: String,
    val method: String,
    val url: String,
    val resourceType: String,
)

interface YuukaPlugin {
    val id: String
    val iconKey: String
    val hasSettings: Boolean
    val defaultEnabled: Boolean get() = false

    fun onInterceptRequest(
        tabId: String,
        request: WebResourceRequest,
        configJson: String,
    ): WebResourceResponse? = null

    fun documentStartJs(configJson: String): String? = null

    fun documentEndJs(configJson: String): String? = null

    fun onExternalScheme(
        url: String,
        configJson: String,
    ): ExternalSchemeDecision = ExternalSchemeDecision.Pass
}

class PluginHost(
    adBlockHostsProvider: () -> Set<String>,
) {
    constructor(adBlockHosts: Set<String>) : this({ adBlockHosts })

    @Volatile
    var onAdBlockedListener: ((tabId: String) -> Unit)? = null

    @Volatile
    var onMediaSniffedListener: ((SniffedMediaCandidate) -> Unit)? = null

    @Volatile
    var onDevToolsRequestListener: ((DevToolsNetworkCandidate) -> Unit)? = null

    private val adBlockPlugin = AdBlockPlugin(adBlockHostsProvider)
    private val mediaSnifferPlugin = MediaSnifferPlugin { candidate -> onMediaSniffedListener?.invoke(candidate) }

    val plugins: List<YuukaPlugin> = listOf(
        adBlockPlugin,
        ReaderPlugin(),
        DevToolsPlugin(),
        mediaSnifferPlugin,
        WebDarkPlugin(),
        UnlockCopyZoomPlugin(),
        AppLinkGuardPlugin(),
        AiTranslatePlugin(),
        AiSummaryPlugin(),
        AiAutofillPlugin(),
        AiUserscriptPlugin(),
    )

    private val _states = MutableStateFlow(
        plugins.associate { plugin ->
            plugin.id to PluginRuntimeState(
                id = plugin.id,
                iconKey = plugin.iconKey,
                hasSettings = plugin.hasSettings,
                enabled = plugin.defaultEnabled,
                configJson = "{}",
            )
        },
    )
    val states: StateFlow<Map<String, PluginRuntimeState>> = _states.asStateFlow()

    fun isEnabled(pluginId: String): Boolean = _states.value[pluginId]?.enabled == true

    fun setEnabled(pluginId: String, enabled: Boolean) {
        _states.update { current ->
            val existing = current[pluginId] ?: return@update current
            current + (pluginId to existing.copy(enabled = enabled))
        }
        if (pluginId == PluginIds.ADBLOCK && !enabled) {
            adBlockPlugin.trimMemory()
        }
    }

    fun updateConfig(pluginId: String, configJson: String) {
        val normalized = configJson.ifBlank { "{}" }
        _states.update { current ->
            val existing = current[pluginId] ?: return@update current
            current + (pluginId to existing.copy(configJson = normalized))
        }
        if (pluginId == PluginIds.ADBLOCK && isEnabled(PluginIds.ADBLOCK)) {
            adBlockPlugin.updateConfig(normalized)
        }
    }

    fun restoreStates(saved: List<PluginSavedState>) {
        val savedById = saved.associateBy { it.id }
        _states.update { current ->
            plugins.associate { plugin ->
                val savedEntry = savedById[plugin.id]
                val existing = current.getValue(plugin.id)
                plugin.id to existing.copy(
                    enabled = savedEntry?.enabled ?: plugin.defaultEnabled,
                    configJson = savedEntry?.configJson?.ifBlank { "{}" } ?: "{}",
                )
            }
        }
        val adState = _states.value[PluginIds.ADBLOCK]
        if (adState?.enabled == true) adBlockPlugin.updateConfig(adState.configJson)
        else adBlockPlugin.trimMemory()
    }

    fun onInterceptRequest(tabId: String, request: WebResourceRequest): WebResourceResponse? {
        val snapshot = _states.value
        val adState = snapshot[PluginIds.ADBLOCK]
        if (adState?.enabled == true) {
            val response = adBlockPlugin.onInterceptRequest(tabId, request, adState.configJson)
            if (response != null) {
                onAdBlockedListener?.invoke(tabId)
                return response
            }
        }
        val snifferState = snapshot[PluginIds.MEDIA_SNIFFER]
        if (snifferState?.enabled == true) {
            mediaSnifferPlugin.onInterceptRequest(tabId, request, snifferState.configJson)
        }
        val devToolsState = snapshot[PluginIds.DEVTOOLS]
        if (devToolsState?.enabled == true) {
            val reqUrl = request.url?.toString().orEmpty()
            if (reqUrl.startsWith("http", ignoreCase = true)) {
                val headers = request.requestHeaders
                val accept = headers?.entries?.firstOrNull { it.key.equals("Accept", ignoreCase = true) }?.value
                onDevToolsRequestListener?.invoke(
                    DevToolsNetworkCandidate(
                        tabId = tabId,
                        method = request.method.orEmpty().ifBlank { "GET" },
                        url = reqUrl,
                        resourceType = DevToolsPlugin.inferResourceType(reqUrl, accept, request.isForMainFrame),
                    ),
                )
            }
        }
        return null
    }

    fun collectDocumentStartScripts(): List<Pair<String, String>> {
        val snapshot = _states.value
        val result = ArrayList<Pair<String, String>>()
        for (plugin in plugins) {
            val state = snapshot[plugin.id] ?: continue
            if (!state.enabled) continue
            val js = plugin.documentStartJs(state.configJson)
            if (!js.isNullOrBlank()) {
                result += plugin.id to js
            }
        }
        return result
    }

    fun collectDocumentStartJs(): String? {
        val scripts = collectDocumentStartScripts()
        if (scripts.isEmpty()) return null
        return scripts.joinToString("\n") { it.second }
    }

    fun collectDocumentEndJs(): String? {
        val snapshot = _states.value
        val scripts = ArrayList<String>()
        for (plugin in plugins) {
            val state = snapshot[plugin.id] ?: continue
            if (!state.enabled) continue
            val js = plugin.documentEndJs(state.configJson)
            if (!js.isNullOrBlank()) {
                scripts += js
            }
        }
        if (scripts.isEmpty()) return null
        return scripts.joinToString("\n")
    }

    fun onExternalScheme(url: String): ExternalSchemeDecision {
        val snapshot = _states.value
        for (plugin in plugins) {
            val state = snapshot[plugin.id] ?: continue
            if (!state.enabled) continue
            if (plugin.onExternalScheme(url, state.configJson) == ExternalSchemeDecision.Block) {
                return ExternalSchemeDecision.Block
            }
        }
        return ExternalSchemeDecision.Pass
    }

    fun buildReaderExtractJs(): String? {
        if (!isEnabled(PluginIds.READER)) return null
        return ReaderPlugin.EXTRACT_EXPRESSION_JS
    }

    fun buildDevToolsDocumentStartJs(): String = DevToolsPlugin.RUNTIME_JS

    fun buildMediaScanJs(): String = MediaSnifferPlugin.SCAN_MEDIA_JS

    fun trimMemory() {
        if (!isEnabled(PluginIds.ADBLOCK)) {
            adBlockPlugin.trimMemory()
        }
    }

    companion object {
        fun parseAdBlockHosts(inputStream: InputStream): Set<String> {
            val hosts = HashSet<String>(512)
            inputStream.bufferedReader().useLines { lines ->
                lines.forEach { rawLine ->
                    val stripped = rawLine
                        .substringBefore('#')
                        .trim()
                        .removePrefix("0.0.0.0 ")
                        .removePrefix("127.0.0.1 ")
                        .removePrefix("||")
                        .substringBefore('^')
                        .trim()
                        .lowercase()
                    if (stripped.isNotEmpty() && '.' in stripped && !stripped.contains(' ')) {
                        hosts += stripped
                    }
                }
            }
            return hosts
        }

        fun loadAdBlockHosts(context: Context): Set<String> = runCatching {
            context.assets.open("adblock_hosts.txt").use { parseAdBlockHosts(it) }
        }.getOrDefault(emptySet())

        fun createFromContext(context: Context): PluginHost {
            val appContext = context.applicationContext
            return PluginHost { loadAdBlockHosts(appContext) }
        }
    }
}
