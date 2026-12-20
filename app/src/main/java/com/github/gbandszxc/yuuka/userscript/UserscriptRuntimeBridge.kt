package com.github.gbandszxc.yuuka.userscript

import android.content.Context
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.ScriptHandler
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.github.gbandszxc.yuuka.data.net.SharedHttp
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.lang.ref.WeakReference
import java.net.SocketTimeoutException
import java.util.Base64
import java.util.Collections
import java.util.UUID
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import com.github.gbandszxc.yuuka.i18n.AppLocale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

class UserscriptRuntimeBridge(
    private val store: UserscriptStore,
    private val hostActions: UserscriptHostActions,
    private val activeAccountId: StateFlow<String>,
    private val okHttpClient: OkHttpClient = SharedHttp.client,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val localeTagProvider: () -> String = {
        AppLocale.userscriptLocaleTag(java.util.Locale.getDefault())
    },
) {
    private class PreparedScript(
        val id: String,
        val origins: Set<String>,
        val runnerJs: String,
    )

    private class SharedInjectionBundle(
        val enabledScripts: List<InstalledUserscript>,
        val scriptsJsonArray: JSONArray,
        val bootstrapOrigins: Set<String>,
        val runners: List<PreparedScript>,
        val storage: JSONObject,
        val bootstrapAsset: String,
    )

    private class TabRuntime(
        val tabId: String,
        val accountId: String,
        val runtimeToken: String,
        var webViewRef: WeakReference<WebView>,
        val scriptHandlers: MutableList<ScriptHandler> = mutableListOf(),
        var storage: JSONObject = JSONObject(),
        var storageHandler: ScriptHandler? = null,
        var bootstrapOrigins: Set<String> = emptySet(),
        val notificationKeys: ConcurrentHashMap<String, String> = ConcurrentHashMap(),
        val activeRequests: ConcurrentHashMap<String, Call> = ConcurrentHashMap(),
        val activeDownloads: ConcurrentHashMap<String, Job> = ConcurrentHashMap(),
        var listenerAttached: Boolean = false,
        @Volatile var detached: Boolean = false,
        @Volatile var refreshJob: Job? = null,
    )

    private val tabs = ConcurrentHashMap<String, TabRuntime>()
    private val storageLock = Mutex()
    private val detachedWebViews: MutableSet<WebView> =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))
    private val _menuCommandsByTab = MutableStateFlow<Map<String, List<RegisteredMenuCommand>>>(emptyMap())
    val menuCommandsByTab: StateFlow<Map<String, List<RegisteredMenuCommand>>> = _menuCommandsByTab.asStateFlow()

    @Volatile
    private var cachedBootstrapJs: String? = null

    private fun runtimeFor(tabId: String, webView: WebView): TabRuntime =
        tabs.compute(tabId) { _, existing ->
            existing?.takeUnless { it.detached }?.apply { webViewRef = WeakReference(webView) }
                ?: TabRuntime(
                    tabId = tabId,
                    accountId = activeAccountId.value,
                    runtimeToken = UUID.randomUUID().toString(),
                    webViewRef = WeakReference(webView),
                )
        }!!

    fun attachToWebView(tabId: String, webView: WebView) {
        if (detachedWebViews.contains(webView)) return
        val runtime = runtimeFor(tabId, webView)
        runOnMain {
            if (runtime.detached || detachedWebViews.contains(webView)) return@runOnMain
            if (!runtime.listenerAttached &&
                WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
            ) {
                WebViewCompat.addWebMessageListener(
                    webView,
                    BRIDGE_NAME,
                    setOf("*"),
                ) { _, message, _, _, replyProxy ->
                    if (message.type != WebMessageCompat.TYPE_STRING) return@addWebMessageListener
                    val payload = message.data ?: return@addWebMessageListener
                    handleBridgeMessage(tabId, payload, replyProxy)
                }
                runtime.listenerAttached = true
            }
        }

        refreshScriptsForWebView(tabId, webView)
    }

    fun refreshAllWebViews(targets: List<Pair<String, WebView>>) {
        if (targets.isEmpty()) return
        scope.launch {
            val context = targets.first().second.context.applicationContext
            val bundle = loadSharedBundle(context)
            for ((tabId, webView) in targets) {
                if (detachedWebViews.contains(webView)) continue
                val runtime = runtimeFor(tabId, webView)
                runtime.refreshJob?.cancel()
                if (bundle.enabledScripts.isEmpty()) {
                    clearMenuCommands(tabId)
                }
                installFromBundle(runtime, webView, bundle, applyNow = false)
            }
        }
    }

    fun refreshScriptsForWebView(tabId: String, webView: WebView): Job {
        if (detachedWebViews.contains(webView)) return Job().apply { complete() }
        val runtime = runtimeFor(tabId, webView)
        runtime.refreshJob?.cancel()

        val job = scope.launch {
            val bundle = loadSharedBundle(webView.context.applicationContext)
            if (bundle.enabledScripts.isEmpty()) {
                clearMenuCommands(tabId)
            }
            installFromBundle(runtime, webView, bundle, applyNow = true)
        }
        runtime.refreshJob = job
        return job
    }

    private suspend fun loadSharedBundle(context: Context): SharedInjectionBundle {
        val enabledScripts = store.getEnabledScripts()
        if (enabledScripts.isEmpty()) {
            return SharedInjectionBundle(
                enabledScripts = emptyList(),
                scriptsJsonArray = JSONArray(),
                bootstrapOrigins = emptySet(),
                runners = emptyList(),
                storage = JSONObject(),
                bootstrapAsset = "",
            )
        }
        val bootstrapAsset = getBootstrapJs(context)
        val ids = enabledScripts.map { it.id }
        val resourcesByScript = store.getCachedResourcesBatch(ids)
        val valuesByScript = store.getValuesBatch(ids)
        val localeTag = localeTagProvider()

        val scriptsJsonArray = JSONArray()
        val runners = ArrayList<PreparedScript>(enabledScripts.size)
        val bootstrapOrigins = LinkedHashSet<String>()
        var bootstrapAll = false
        val storage = JSONObject()

        for (script in enabledScripts) {
            val cached = resourcesByScript[script.id].orEmpty()
            val requiresText = cached
                .filter { it.kind == CachedUserscriptResource.KIND_REQUIRE }
                .mapNotNull { it.contentText }

            val resourceTexts = JSONObject()
            val resourceDataUris = JSONObject()
            val resourceMetaList = JSONArray()
            for (item in cached) {
                if (item.kind == CachedUserscriptResource.KIND_RESOURCE) {
                    if (item.contentText != null) resourceTexts.put(item.name, item.contentText)
                    if (item.dataUri != null) resourceDataUris.put(item.name, item.dataUri)
                    resourceMetaList.put(
                        JSONObject().apply {
                            put("name", item.name)
                            put("url", item.url)
                            put("meta", item.url)
                        },
                    )
                }
            }

            val meta = script.metadata
            val origins = UserscriptUrlMatcher.originRulesFor(meta)
            if ("*" in origins) bootstrapAll = true else bootstrapOrigins.addAll(origins)
            scriptsJsonArray.put(
                JSONObject().apply {
                    put("id", script.id)
                    put("name", meta.name)
                    put("displayName", meta.displayName(localeTag))
                    put("namespace", meta.namespace)
                    put("version", meta.version)
                    put("description", meta.description)
                    put("author", meta.author)
                    put("iconUrl", meta.iconUrl ?: JSONObject.NULL)
                    put("homepageUrl", meta.homepageUrl ?: JSONObject.NULL)
                    put("supportUrl", meta.supportUrl ?: JSONObject.NULL)
                    put("updateUrl", meta.updateUrl ?: JSONObject.NULL)
                    put("downloadUrl", meta.downloadUrl ?: JSONObject.NULL)
                    put("matches", JSONArray(meta.matches))
                    put("includes", JSONArray(meta.includes))
                    put("excludes", JSONArray(meta.excludes))
                    put("excludeMatches", JSONArray(meta.excludeMatches))
                    put("grants", JSONArray(meta.grants))
                    put("connects", JSONArray(meta.connects))
                    put("resources", resourceMetaList)
                    put("runAt", meta.runAt.wire)
                    put("noFrames", meta.noFrames)
                    put("metaHeaderText", meta.metaHeaderText)
                    put("resourceTexts", resourceTexts)
                    put("resourceDataUris", resourceDataUris)
                },
            )
            val values = JSONObject()
            for ((key, raw) in valuesByScript[script.id].orEmpty()) {
                values.put(key, runCatching { JSONTokener(raw).nextValue() }.getOrDefault(raw))
            }
            storage.put(script.id, values)
            runners.add(PreparedScript(script.id, origins, buildRunnerBody(script.id, requiresText, script.sourceCode)))
        }

        return SharedInjectionBundle(
            enabledScripts = enabledScripts,
            scriptsJsonArray = scriptsJsonArray,
            bootstrapOrigins = if (bootstrapAll) ALL_ORIGINS else bootstrapOrigins,
            runners = runners,
            storage = storage,
            bootstrapAsset = bootstrapAsset,
        )
    }

    private suspend fun installFromBundle(
        runtime: TabRuntime,
        webView: WebView,
        bundle: SharedInjectionBundle,
        applyNow: Boolean,
    ) = storageLock.withLock {
        val clonedStorage = JSONObject(bundle.storage.toString())
        val notificationKeys = bundle.enabledScripts.associate { script ->
            script.id to runtime.notificationKeys.getOrPut(script.id) { UUID.randomUUID().toString() }
        }
        val supportsDocStart = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        val scriptsToInstall = ArrayList<Pair<String, Set<String>>>()
        if (bundle.enabledScripts.isEmpty()) {
            scriptsToInstall.add(buildBlobHookScript(runtime.runtimeToken) to ALL_ORIGINS)
        } else {
            val configJson = JSONObject().apply {
                put("token", runtime.runtimeToken)
                put("scripts", bundle.scriptsJsonArray)
                put("notificationKeys", JSONObject(notificationKeys))
            }.toString()
            val bootstrapScript = buildString(configJson.length + bundle.bootstrapAsset.length + 96) {
                append(";(function(){\nconst __YUUKA_RUNTIME_BOOTSTRAP__ = ")
                append(configJson)
                append(";\n")
                append(bundle.bootstrapAsset)
                append("\n})();")
            }
            if ("*" !in bundle.bootstrapOrigins) {
                scriptsToInstall.add(buildBlobHookScript(runtime.runtimeToken) to ALL_ORIGINS)
            }
            scriptsToInstall.add(bootstrapScript to bundle.bootstrapOrigins)
            for (runner in bundle.runners) {
                scriptsToInstall.add(wrapRunnerScript(runtime.runtimeToken, runner.id, runner.runnerJs) to runner.origins)
            }
        }

        withContext(Dispatchers.Main) {
            if (
                runtime.detached ||
                runtime.accountId != activeAccountId.value ||
                tabs[runtime.tabId] !== runtime ||
                runtime.webViewRef.get() !== webView ||
                detachedWebViews.contains(webView)
            ) {
                return@withContext
            }
            runtime.scriptHandlers.forEach { runCatching { it.remove() } }
            runtime.scriptHandlers.clear()
            runtime.bootstrapOrigins = bundle.bootstrapOrigins

            if (supportsDocStart) {
                for ((jsCode, origins) in scriptsToInstall) {
                    val handler = WebViewCompat.addDocumentStartJavaScript(webView, jsCode, origins)
                    runtime.scriptHandlers.add(handler)
                }
            }

            runtime.storage = clonedStorage
            val currentUrl = webView.url
            if (applyNow && !currentUrl.isNullOrBlank() && currentUrl != "about:blank" && bundle.enabledScripts.isNotEmpty()) {
                for ((jsCode, _) in scriptsToInstall) {
                    webView.evaluateJavascript(jsCode, null)
                }
            }
            if (bundle.enabledScripts.isNotEmpty()) {
                updateStorageScript(runtime, webView, applyNow = applyNow)
            } else {
                runtime.storageHandler?.remove()
                runtime.storageHandler = null
            }
        }
    }

    private fun buildBlobHookScript(runtimeToken: String): String {
        val quotedToken = JSONObject.quote(runtimeToken)
        return """
            ;(function(){
              if (window.__yuukaBlobHooked) return;
              window.__yuukaBlobHooked = true;
              const token = $quotedToken;
              let c = 0;
              function send(anchor) {
                const href = anchor.getAttribute("href") || "";
                if (!anchor.hasAttribute("download") || (!href.startsWith("blob:") && !href.startsWith("data:"))) return false;
                const name = anchor.getAttribute("download") || "download";
                const bridge = window.__yuukaGmBridge;
                if (!bridge || typeof bridge.postMessage !== "function") return false;
                const reqId = "blob_" + (++c);
                if (href.startsWith("data:")) {
                  bridge.postMessage(JSON.stringify({ token, type: "gm_download_blob", reqId, filename: name, mimeType: "application/octet-stream", base64: href }));
                  return true;
                }
                fetch(href).then(r => r.blob()).then(b => new Promise((res, rej) => {
                  const fr = new FileReader();
                  fr.onload = () => res([b.type || "application/octet-stream", String(fr.result || "")]);
                  fr.onerror = rej;
                  fr.readAsDataURL(b);
                })).then(([mimeType, dataUrl]) => {
                  bridge.postMessage(JSON.stringify({ token, type: "gm_download_blob", reqId, filename: name, mimeType, base64: dataUrl }));
                }).catch(() => {});
                return true;
              }
              const origClick = HTMLAnchorElement.prototype.click;
              HTMLAnchorElement.prototype.click = function() {
                if (send(this)) return;
                return origClick.apply(this, arguments);
              };
              document.addEventListener("click", function(ev) {
                if (ev.defaultPrevented) return;
                const a = ev.target && ev.target.closest ? ev.target.closest("a[download]") : null;
                if (a && send(a)) ev.preventDefault();
              }, false);
            })();
        """.trimIndent()
    }

    private fun updateStorageScript(runtime: TabRuntime, webView: WebView, applyNow: Boolean = true) {
        if (runtime.bootstrapOrigins.isEmpty()) return
        val stateKey = JSONObject.quote("__yuuka_state_" + runtime.runtimeToken)
        val storage = JSONObject.quote(runtime.storage.toString())
        val code = "window[Symbol.for($stateKey)]?.applyStorage(JSON.parse($storage));"
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            runtime.storageHandler?.remove()
            runtime.storageHandler = WebViewCompat.addDocumentStartJavaScript(webView, code, runtime.bootstrapOrigins)
        }
        if (applyNow && !webView.url.isNullOrBlank() && webView.url != "about:blank") {
            webView.evaluateJavascript(code, null)
        }
    }

    private fun applyDeltaValue(runtime: TabRuntime, webView: WebView, scriptId: String, key: String, value: Any?) {
        if (runtime.bootstrapOrigins.isEmpty()) return
        val stateKey = JSONObject.quote("__yuuka_state_" + runtime.runtimeToken)
        val qId = JSONObject.quote(scriptId)
        val qKey = JSONObject.quote(key)
        val hasVal = value != null
        val qVal = if (hasVal) JSONObject.quote(value.toString()) else "null"
        val isJsonStr = value is JSONObject || value is JSONArray
        val valExpr = when {
            !hasVal -> "undefined"
            isJsonStr -> "JSON.parse($qVal)"
            value is String -> JSONObject.quote(value)
            else -> value.toString()
        }
        val code = "window[Symbol.for($stateKey)]?.applyValue?.($qId, $qKey, $hasVal, $valExpr);"
        if (!webView.url.isNullOrBlank() && webView.url != "about:blank") {
            webView.evaluateJavascript(code, null)
        }
    }

    fun onPageStarted(tabId: String) {
    }

    fun clearMenuCommands(tabId: String) {
        _menuCommandsByTab.update { current ->
            if (tabId in current) current - tabId else current
        }
    }

    fun detachWebView(tabId: String, webView: WebView? = null) {
        val runtime = tabs.remove(tabId)
        clearMenuCommands(tabId)
        if (runtime == null) {
            if (webView != null) {
                detachedWebViews.add(webView)
            }
            return
        }

        runtime.detached = true
        runtime.refreshJob?.cancel()
        runtime.activeRequests.values.forEach { runCatching { it.cancel() } }
        runtime.activeRequests.clear()
        runtime.activeDownloads.values.forEach { it.cancel() }
        runtime.activeDownloads.clear()

        val targetWebView = webView ?: runtime.webViewRef.get()
        runtime.webViewRef.clear()
        val shouldCleanNative = targetWebView != null && detachedWebViews.add(targetWebView)
        val handlers = runtime.scriptHandlers.toList()
        runtime.scriptHandlers.clear()
        if (!shouldCleanNative) return

        // Chromium ScriptHandler.remove() dereferences null native AwContents and SIGSEGVs if called after WebView.destroy().
        runOnMain {
            handlers.forEach { runCatching { it.remove() } }
            runtime.storageHandler?.let { runCatching { it.remove() } }
            if (runtime.listenerAttached &&
                WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
            ) {
                runCatching { WebViewCompat.removeWebMessageListener(targetWebView, BRIDGE_NAME) }
            }
        }
    }

    fun invokeMenuCommand(webView: WebView, commandId: String) {
        if (detachedWebViews.contains(webView)) return
        val script = "window.__yuukaInvokeMenu && window.__yuukaInvokeMenu(" +
            JSONObject.quote(commandId) + ");"
        runOnMain(webView) {
            if (!detachedWebViews.contains(webView)) {
                webView.evaluateJavascript(script, null)
            }
        }
    }

    private fun buildRunnerBody(
        scriptId: String,
        requiresText: List<String>,
        sourceCode: String,
    ): String {
        val safeSourceName = scriptId.replace(SAFE_SOURCE_NAME_REGEX, "_")
        return buildString {
            append("const fn = function(GM_info, GM_getValue, GM_setValue, GM_deleteValue, GM_listValues, ")
            append("GM_addValueChangeListener, GM_removeValueChangeListener, GM_xmlhttpRequest, GM_download, ")
            append("GM_addStyle, GM_addElement, GM_getResourceText, GM_getResourceURL, GM_registerMenuCommand, ")
            append("GM_unregisterMenuCommand, GM_openInTab, GM_setClipboard, GM_notification, GM_log, ")
            append("GM, unsafeWindow, window) {\n")
            for (req in requiresText) {
                append(req)
                append("\n;\n")
            }
            append(sourceCode)
            append("\n//# sourceURL=yuuka-userscript:///")
            append(safeSourceName)
            append(".user.js\n")
            append("};\n")
        }
    }

    // Compiling each script as a native ScriptHandler function avoids eval/new Function CSP rejections.
    private fun wrapRunnerScript(runtimeToken: String, scriptId: String, body: String): String {
        val quotedToken = JSONObject.quote(runtimeToken)
        val quotedId = JSONObject.quote(scriptId)
        return buildString(body.length + 180) {
            append(";(function(){\n")
            append(body)
            append("const reg = window[Symbol.for(\"__yuuka_reg_\" + ")
            append(quotedToken)
            append(")];\n")
            append("if (typeof reg === \"function\") reg(")
            append(quotedToken)
            append(", ")
            append(quotedId)
            append(", fn);\n")
            append("})();")
        }
    }

    private fun handleBridgeMessage(
        tabId: String,
        rawMessage: String,
        replyProxy: JavaScriptReplyProxy,
    ) {
        val runtime = tabs[tabId] ?: return
        val msg = runCatching { JSONObject(rawMessage) }.getOrNull() ?: return
        if (msg.optString("token") != runtime.runtimeToken) return

        when (msg.optString("type")) {
            "page_init" -> {
                clearMenuCommands(tabId)
            }

            "gm_set_value", "gm_delete_value" -> {
                val scriptId = msg.optString("scriptId")
                val key = msg.optString("key")
                if (!runtime.storage.has(scriptId) || key.isEmpty()) return
                val raw = msg.optString("valueJson").takeIf { msg.optString("type") == "gm_set_value" }
                val value = raw?.let { runCatching { JSONTokener(it).nextValue() }.getOrNull() ?: return }
                scope.launch(Dispatchers.Main.immediate) {
                    storageLock.withLock {
                        if (runtime.accountId != activeAccountId.value) return@withLock
                        for (tab in tabs.values) {
                            if (tab.detached || tab.accountId != runtime.accountId) continue
                            val webView = tab.webViewRef.get() ?: continue
                            val values = tab.storage.optJSONObject(scriptId) ?: continue
                            if (raw == null) values.remove(key) else values.put(key, value)
                            updateStorageScript(tab, webView, applyNow = false)
                            if (tab !== runtime) applyDeltaValue(tab, webView, scriptId, key, value)
                        }
                        if (raw == null) store.deleteValue(scriptId, key) else store.setValue(scriptId, key, raw)
                    }
                }
            }

            "register_menu_command" -> {
                val cmd = RegisteredMenuCommand(
                    tabId = tabId,
                    scriptId = msg.optString("scriptId"),
                    scriptName = msg.optString("scriptName"),
                    commandId = msg.optString("commandId"),
                    caption = msg.optString("caption"),
                )
                if (cmd.commandId.isNotEmpty()) {
                    _menuCommandsByTab.update { current ->
                        val existing = current[tabId].orEmpty()
                        val replaced = existing.filterNot { it.commandId == cmd.commandId } + cmd
                        current + (tabId to replaced)
                    }
                }
            }

            "unregister_menu_command" -> {
                val commandId = msg.optString("commandId")
                if (commandId.isNotEmpty()) {
                    _menuCommandsByTab.update { current ->
                        val existing = current[tabId] ?: return@update current
                        val filtered = existing.filterNot { it.commandId == commandId }
                        if (filtered.isEmpty()) current - tabId else current + (tabId to filtered)
                    }
                }
            }

            "gm_open_in_tab" -> {
                val url = msg.optString("url")
                val active = msg.optBoolean("active", true)
                if (url.isNotEmpty()) {
                    scope.launch(Dispatchers.Main) {
                        hostActions.openTab(url, active)
                    }
                }
            }

            "gm_set_clipboard" -> {
                val text = msg.optString("text", "")
                scope.launch(Dispatchers.Main) {
                    hostActions.copyToClipboard(text)
                }
            }

            "gm_notification" -> {
                val id = msg.optString("scriptId")
                if (runtime.accountId != activeAccountId.value || !runtime.storage.has(id) ||
                    runtime.notificationKeys[id] != msg.optString("notificationKey") || hostActions.isPrivateTab(tabId)) return
                hostActions.showNotification(tabId, id, msg.optString("title").take(120), msg.optString("text").take(500))
            }

            "gm_xhr" -> handleGmXhr(runtime, msg, replyProxy)

            "gm_xhr_abort" -> {
                val reqId = msg.optString("reqId")
                runtime.activeRequests.remove(reqId)?.cancel()
            }

            "gm_download_url" -> handleGmDownloadUrl(runtime, msg, replyProxy)

            "gm_download_blob" -> handleGmDownloadBlob(runtime, msg, replyProxy)

            "gm_download_abort" -> {
                val reqId = msg.optString("reqId")
                runtime.activeDownloads.remove(reqId)?.cancel()
            }
        }
    }

    private fun handleGmXhr(
        runtime: TabRuntime,
        msg: JSONObject,
        replyProxy: JavaScriptReplyProxy,
    ) {
        val reqId = msg.optString("reqId")
        val url = msg.optString("url")
        if (reqId.isEmpty() || url.isEmpty()) return

        val method = msg.optString("method", "GET").uppercase()
        val headersObj = msg.optJSONObject("headers")
        val timeoutMs = msg.optLong("timeout", 0L)
        val responseType = msg.optString("responseType", "").lowercase()
        val overrideMimeType = msg.optString("overrideMimeType", "").ifBlank { null }
        val anonymous = msg.optBoolean("anonymous", false)
        val user = msg.optString("user", "").ifBlank { null }
        val password = msg.optString("password", "").ifBlank { null }
        val dataIsBase64 = msg.optBoolean("dataIsBase64", false)
        val dataText = if (msg.isNull("dataText")) null else msg.optString("dataText", "")
        val dataBase64 = if (msg.isNull("dataBase64")) null else msg.optString("dataBase64", "")

        scope.launch(Dispatchers.IO) {
            var call: Call? = null
            try {
                val requestBuilder = Request.Builder().url(url)
                val headerMap = LinkedHashMap<String, String>()
                if (headersObj != null) {
                    val keys = headersObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = headersObj.optString(k, "")
                        headerMap[k] = v
                        requestBuilder.header(k, v)
                    }
                }

                if (headerMap.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                    requestBuilder.header("User-Agent", DEFAULT_USER_AGENT)
                }

                val isPrivate = hostActions.isPrivateTab(runtime.tabId)
                if (!anonymous &&
                    headerMap.keys.none { it.equals("Cookie", ignoreCase = true) }
                ) {
                    val cookie = hostActions.downloadCookie(url, isPrivate)
                    if (!cookie.isNullOrBlank()) {
                        requestBuilder.header("Cookie", cookie)
                    }
                }

                if (!user.isNullOrEmpty() &&
                    headerMap.keys.none { it.equals("Authorization", ignoreCase = true) }
                ) {
                    requestBuilder.header("Authorization", Credentials.basic(user, password.orEmpty()))
                }

                val contentTypeHeader = headerMap.entries
                    .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                    ?.value

                val allowsBody = method != "GET" && method != "HEAD"
                val requestBody = if (allowsBody) {
                    val bodyBytes = when {
                        dataIsBase64 && dataBase64 != null -> Base64.getDecoder().decode(dataBase64)
                        dataText != null -> dataText.toByteArray(Charsets.UTF_8)
                        method == "POST" || method == "PUT" || method == "PATCH" -> ByteArray(0)
                        else -> null
                    }
                    if (bodyBytes != null) {
                        val mediaType = (contentTypeHeader ?: if (dataIsBase64) {
                            "application/octet-stream"
                        } else {
                            "text/plain; charset=utf-8"
                        }).toMediaTypeOrNull()
                        bodyBytes.toRequestBody(mediaType)
                    } else {
                        null
                    }
                } else {
                    null
                }

                requestBuilder.method(method, requestBody)

                val client = if (timeoutMs > 0L) {
                    okHttpClient.newBuilder()
                        .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                        .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                        .build()
                } else {
                    okHttpClient
                }

                call = client.newCall(requestBuilder.build())
                runtime.activeRequests[reqId] = call

                call.execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    if (!anonymous) {
                        response.headers("Set-Cookie").forEach { setCookie ->
                            hostActions.setDownloadCookie(finalUrl, isPrivate, setCookie)
                        }
                    }

                    val rawHeaders = buildString {
                        val headers = response.headers
                        for (i in 0 until headers.size) {
                            if (i > 0) append("\r\n")
                            append(headers.name(i)).append(": ").append(headers.value(i))
                        }
                    }

                    postReply(
                        replyProxy,
                        JSONObject().apply {
                            put("type", "gm_xhr_event")
                            put("reqId", reqId)
                            put("event", "readystatechange")
                            put("readyState", 2)
                            put("status", response.code)
                            put("statusText", response.message)
                            put("responseHeaders", rawHeaders)
                            put("finalUrl", finalUrl)
                        },
                    )

                    val body = response.body
                    val totalBytes = body?.contentLength() ?: -1L
                    if (totalBytes > MAX_GM_XHR_BYTES) {
                        throw IOException("GM_xmlhttpRequest response exceeds size limit")
                    }
                    val buffer = ByteArrayOutputStream()
                    if (body != null) {
                        body.byteStream().use { input ->
                            val chunk = ByteArray(8192)
                            var loaded = 0L
                            var lastProgressAt = 0L
                            while (true) {
                                val read = input.read(chunk)
                                if (read < 0) break
                                loaded += read
                                if (loaded > MAX_GM_XHR_BYTES) {
                                    throw IOException("GM_xmlhttpRequest response exceeds size limit")
                                }
                                buffer.write(chunk, 0, read)
                                val now = System.currentTimeMillis()
                                if (now - lastProgressAt >= 120L) {
                                    lastProgressAt = now
                                    postReply(
                                        replyProxy,
                                        JSONObject().apply {
                                            put("type", "gm_xhr_event")
                                            put("reqId", reqId)
                                            put("event", "progress")
                                            put("lengthComputable", totalBytes > 0L)
                                            put("loaded", loaded)
                                            put("total", if (totalBytes > 0L) totalBytes else 0L)
                                            put("finalUrl", finalUrl)
                                            put("status", response.code)
                                            put("statusText", response.message)
                                            put("responseHeaders", rawHeaders)
                                        },
                                    )
                                }
                            }
                        }
                    }

                    val bytes = buffer.toByteArray()
                    val effectiveMediaType = overrideMimeType?.toMediaTypeOrNull() ?: body?.contentType()
                    val mimeType = effectiveMediaType?.let { "${it.type}/${it.subtype}" }
                        ?: "application/octet-stream"
                    val charset = effectiveMediaType?.charset(Charsets.UTF_8) ?: Charsets.UTF_8

                    val loadPayload = JSONObject().apply {
                        put("type", "gm_xhr_event")
                        put("reqId", reqId)
                        put("event", "load")
                        put("status", response.code)
                        put("statusText", response.message)
                        put("responseHeaders", rawHeaders)
                        put("finalUrl", finalUrl)
                        put("mimeType", mimeType)
                        if (responseType == "blob" || responseType == "arraybuffer") {
                            put("bodyBase64", Base64.getEncoder().encodeToString(bytes))
                        } else {
                            put("bodyText", String(bytes, charset))
                        }
                    }
                    postReply(replyProxy, loadPayload)
                }
            } catch (err: IOException) {
                val eventName = when {
                    call?.isCanceled() == true -> "abort"
                    err is SocketTimeoutException -> "timeout"
                    else -> "error"
                }
                postReply(
                    replyProxy,
                    JSONObject().apply {
                        put("type", "gm_xhr_event")
                        put("reqId", reqId)
                        put("event", eventName)
                        put("errorMessage", err.message ?: eventName)
                    },
                )
            } catch (err: Throwable) {
                if (err is CancellationException) throw err
                postReply(
                    replyProxy,
                    JSONObject().apply {
                        put("type", "gm_xhr_event")
                        put("reqId", reqId)
                        put("event", "error")
                        put("errorMessage", err.message ?: "Request failed")
                    },
                )
            } finally {
                runtime.activeRequests.remove(reqId)
            }
        }
    }

    private fun handleGmDownloadUrl(
        runtime: TabRuntime,
        msg: JSONObject,
        replyProxy: JavaScriptReplyProxy,
    ) {
        val reqId = msg.optString("reqId")
        val url = msg.optString("url")
        val filename = msg.optString("filename", "download").ifBlank { "download" }
        if (reqId.isEmpty() || url.isEmpty()) return

        val headersMap = LinkedHashMap<String, String>()
        val headersObj = msg.optJSONObject("headers")
        if (headersObj != null) {
            val keys = headersObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                headersMap[k] = headersObj.optString(k, "")
            }
        }
        val incognito = hostActions.isPrivateTab(runtime.tabId)
        if (headersMap.keys.none { it.equals("Cookie", ignoreCase = true) }) {
            val cookie = runCatching { hostActions.downloadCookie(url, incognito) }.getOrNull()
            if (!cookie.isNullOrBlank()) {
                headersMap["Cookie"] = cookie
            }
        }

        val job = scope.launch(Dispatchers.IO) {
            try {
                var lastProgressAt = 0L
                val result = hostActions.downloadUrl(incognito, url, filename, headersMap) { loaded, total ->
                    val now = System.currentTimeMillis()
                    if (now - lastProgressAt >= 100L || (total > 0L && loaded >= total)) {
                        lastProgressAt = now
                        scope.launch(Dispatchers.Main) {
                            runCatching {
                                replyProxy.postMessage(
                                    JSONObject().apply {
                                        put("type", "gm_download_progress")
                                        put("reqId", reqId)
                                        put("lengthComputable", total > 0L)
                                        put("loaded", loaded)
                                        put("total", if (total > 0L) total else 0L)
                                    }.toString(),
                                )
                            }
                        }
                    }
                }
                result.fold(
                    onSuccess = {
                        postReply(
                            replyProxy,
                            JSONObject().apply {
                                put("type", "gm_download_done")
                                put("reqId", reqId)
                            },
                        )
                    },
                    onFailure = { err ->
                        postReply(
                            replyProxy,
                            JSONObject().apply {
                                put("type", "gm_download_error")
                                put("reqId", reqId)
                                put("error", "not_succeeded")
                                put("details", err.message ?: "Download failed")
                            },
                        )
                    },
                )
            } catch (err: CancellationException) {
                throw err
            } finally {
                runtime.activeDownloads.remove(reqId)
            }
        }
        runtime.activeDownloads[reqId] = job
    }

    private fun handleGmDownloadBlob(
        runtime: TabRuntime,
        msg: JSONObject,
        replyProxy: JavaScriptReplyProxy,
    ) {
        val reqId = msg.optString("reqId")
        val filename = msg.optString("filename", "download").ifBlank { "download" }
        val mimeType = msg.optString("mimeType", "application/octet-stream")
            .ifBlank { "application/octet-stream" }
        val base64Data = msg.optString("base64", "")
        if (reqId.isEmpty()) return

        val incognito = hostActions.isPrivateTab(runtime.tabId)
        val job = scope.launch(Dispatchers.IO) {
            try {
                val result = hostActions.downloadBlob(incognito, base64Data, mimeType, filename)
                result.fold(
                    onSuccess = {
                        postReply(
                            replyProxy,
                            JSONObject().apply {
                                put("type", "gm_download_done")
                                put("reqId", reqId)
                            },
                        )
                    },
                    onFailure = { err ->
                        postReply(
                            replyProxy,
                            JSONObject().apply {
                                put("type", "gm_download_error")
                                put("reqId", reqId)
                                put("error", "not_succeeded")
                                put("details", err.message ?: "Blob save failed")
                            },
                        )
                    },
                )
            } catch (err: CancellationException) {
                throw err
            } finally {
                runtime.activeDownloads.remove(reqId)
            }
        }
        runtime.activeDownloads[reqId] = job
    }

    // JavaScriptReplyProxy must be invoked on the main thread and can expire after page navigation.
    private suspend fun postReply(replyProxy: JavaScriptReplyProxy, payload: JSONObject) {
        withContext(Dispatchers.Main) {
            runCatching { replyProxy.postMessage(payload.toString()) }
        }
    }

    private fun getBootstrapJs(context: Context): String {
        cachedBootstrapJs?.let { return it }
        return synchronized(this) {
            cachedBootstrapJs ?: context.assets.open(BOOTSTRAP_ASSET_NAME)
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
                .also { cachedBootstrapJs = it }
        }
    }

    private fun runOnMain(webView: WebView? = null, block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else if (webView != null) {
            webView.post(block)
        } else {
            scope.launch(Dispatchers.Main) { block() }
        }
    }

    companion object {
        const val BRIDGE_NAME = "__yuukaGmBridge"
        private val ALL_ORIGINS = setOf("*")
        private val SAFE_SOURCE_NAME_REGEX = Regex("[^a-zA-Z0-9._-]")
        private const val MAX_GM_XHR_BYTES = 24L * 1024L * 1024L
        private const val BOOTSTRAP_ASSET_NAME = "userscript_bootstrap.js"
        private const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Yuuka/1.0 Safari/537.36"
    }
}
