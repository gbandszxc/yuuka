package com.github.gbandszxc.yuuka.plugin

import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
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
)

data class PluginInterceptResult(
    val response: WebResourceResponse? = null,
    val blockedByAdBlock: Boolean = false,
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

    private val adBlockPlugin = AdBlockPlugin(adBlockHostsProvider)

    val plugins: List<YuukaPlugin> = listOf(
        adBlockPlugin,
        ReaderPlugin(),
        DevToolsPlugin(),
        MediaSnifferPlugin { candidate -> onMediaSniffedListener?.invoke(candidate) },
        WebDarkPlugin(),
        UnlockCopyZoomPlugin(),
        AppLinkGuardPlugin(),
    )

    private val pluginMap: Map<String, YuukaPlugin> = plugins.associateBy { it.id }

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

    fun getConfigJson(pluginId: String): String = _states.value[pluginId]?.configJson ?: "{}"

    fun setEnabled(pluginId: String, enabled: Boolean) {
        _states.update { current ->
            val existing = current[pluginId] ?: return@update current
            current + (pluginId to existing.copy(enabled = enabled))
        }
    }

    fun updateConfig(pluginId: String, configJson: String) {
        val normalized = configJson.ifBlank { "{}" }
        _states.update { current ->
            val existing = current[pluginId] ?: return@update current
            current + (pluginId to existing.copy(configJson = normalized))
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
    }

    fun interceptRequest(tabId: String, request: WebResourceRequest): PluginInterceptResult {
        val snapshot = _states.value
        for (plugin in plugins) {
            val state = snapshot[plugin.id] ?: continue
            if (!state.enabled) continue
            val response = plugin.onInterceptRequest(tabId, request, state.configJson)
            if (response != null) {
                val isAdBlock = plugin.id == PluginIds.ADBLOCK
                if (isAdBlock) {
                    onAdBlockedListener?.invoke(tabId)
                }
                return PluginInterceptResult(response = response, blockedByAdBlock = isAdBlock)
            }
        }
        return PluginInterceptResult()
    }

    fun onInterceptRequest(tabId: String, request: WebResourceRequest): WebResourceResponse? =
        interceptRequest(tabId, request).response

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

    fun getPlugin(pluginId: String): YuukaPlugin? = pluginMap[pluginId]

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
