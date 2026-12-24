package com.github.gbandszxc.yuuka.ai

import android.graphics.Bitmap
import com.github.gbandszxc.yuuka.browser.DevToolsNetworkEntry
import com.github.gbandszxc.yuuka.plugin.ConsoleLogEntry
import com.github.gbandszxc.yuuka.userscript.UserscriptMetadata
import java.util.Base64
import java.util.Locale
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

interface DevToolsPageBridge {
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
    suspend fun runUserscriptPreview(
        metadata: UserscriptMetadata,
        sourceCode: String,
        verifyJs: String? = null,
        timeoutMs: Long = 8_000L,
    ): String = """{"ok":false,"error":"Preview unavailable"}"""
    suspend fun revertUserscriptPreview(): String = """{"reverted":false}"""
}

private val SENSITIVE_KEY_REGEX = Regex("(?i)(token|auth|session|jwt|secret|key|pass|sid|csrf|bearer)")
private val LINE_SPLIT_REGEX = Regex("\\r?\\n")

private fun isJwtLike(value: String): Boolean =
    value.length > 30 && value.startsWith("eyJ") && value.count { it == '.' } == 2

fun maskSensitiveStorageValue(
    key: String,
    value: String,
    includeSensitive: Boolean,
    exactKeyRequested: Boolean,
): String {
    if (includeSensitive || exactKeyRequested) return value
    if (!SENSITIVE_KEY_REGEX.containsMatchIn(key) && !isJwtLike(value)) return value
    return if (value.length <= 8) {
        "[masked len=${value.length}]"
    } else {
        "[masked len=${value.length}, preview=${value.take(4)}...${value.takeLast(2)}]"
    }
}

fun filterConsoleLogs(
    logs: List<ConsoleLogEntry>,
    tabId: String,
    level: String,
    query: String,
    offset: Int,
    limit: Int,
): JSONObject {
    val normalizedLevel = level.trim().lowercase(Locale.US)
    val needle = query.trim().lowercase(Locale.US)
    val safeOffset = offset.coerceAtLeast(0)
    val safeLimit = limit.coerceIn(1, 100)

    val filtered = logs.filter { entry ->
        if (entry.tabId != tabId) return@filter false
        if (normalizedLevel.isNotEmpty() && normalizedLevel != "all" &&
            entry.level.lowercase(Locale.US) != normalizedLevel
        ) {
            return@filter false
        }
        if (needle.isNotEmpty()) {
            val messageHit = entry.message.lowercase(Locale.US).contains(needle)
            val sourceHit = entry.source.lowercase(Locale.US).contains(needle)
            if (!messageHit && !sourceHit) return@filter false
        }
        true
    }

    val page = filtered.drop(safeOffset).take(safeLimit)
    val items = JSONArray()
    for (entry in page) {
        val message = if (entry.message.length > 1500) {
            entry.message.take(1500) + "…"
        } else {
            entry.message
        }
        items.put(
            JSONObject()
                .put("id", entry.id)
                .put("level", entry.level)
                .put("message", message)
                .put("source", entry.source)
                .put("timestampMs", entry.timestampMs),
        )
    }

    return JSONObject()
        .put("total", filtered.size)
        .put("offset", safeOffset)
        .put("limit", safeLimit)
        .put("hasMore", safeOffset + page.size < filtered.size)
        .put("items", items)
}

fun filterNetworkEntries(
    entries: List<DevToolsNetworkEntry>,
    inPageIdOf: (String) -> String?,
    type: String,
    statusFilter: String,
    query: String,
    offset: Int,
    limit: Int,
): JSONObject {
    val normalizedType = type.trim().lowercase(Locale.US)
    val normalizedStatus = statusFilter.trim().lowercase(Locale.US)
    val needle = query.trim().lowercase(Locale.US)
    val safeOffset = offset.coerceAtLeast(0)
    val safeLimit = limit.coerceIn(1, 100)

    val filtered = entries.filter { entry ->
        val entryType = entry.resourceType.lowercase(Locale.US)
        val typeOk = when (normalizedType) {
            "", "all" -> true
            "fetch_xhr" -> entryType == "fetch" || entryType == "xhr"
            else -> entryType == normalizedType
        }
        if (!typeOk) return@filter false

        val status = entry.status
        val statusOk = when (normalizedStatus) {
            "", "all" -> true
            "failed" -> status != null && (status == 0 || status >= 400)
            "4xx" -> status != null && status in 400..499
            "5xx" -> status != null && status >= 500
            else -> status?.toString() == normalizedStatus
        }
        if (!statusOk) return@filter false

        if (needle.isNotEmpty()) {
            val urlHit = entry.url.lowercase(Locale.US).contains(needle)
            val methodHit = entry.method.lowercase(Locale.US).contains(needle)
            if (!urlHit && !methodHit) return@filter false
        }
        true
    }

    val page = filtered.drop(safeOffset).take(safeLimit)
    val items = JSONArray()
    for (entry in page) {
        val inPageId = inPageIdOf(entry.id)?.takeIf { it.isNotBlank() }
        val hasBody = entry.requestBody.isNotEmpty() ||
            entry.responsePreview.isNotEmpty() ||
            inPageId != null
        items.put(
            JSONObject()
                .put("id", inPageId ?: entry.id)
                .put("method", entry.method)
                .put("status", entry.status ?: JSONObject.NULL)
                .put("durationMs", entry.durationMs ?: JSONObject.NULL)
                .put("type", entry.resourceType)
                .put("url", entry.url)
                .put("contentType", entry.contentType)
                .put("hasBody", hasBody),
        )
    }

    return JSONObject()
        .put("total", filtered.size)
        .put("offset", safeOffset)
        .put("limit", safeLimit)
        .put("hasMore", safeOffset + page.size < filtered.size)
        .put("items", items)
}

fun sliceText(
    text: String,
    grep: String,
    offset: Int,
    limit: Int,
): JSONObject {
    val safeOffset = offset.coerceAtLeast(0)
    val safeLimit = limit.coerceIn(200, 10000)
    val lines = text.split(LINE_SPLIT_REGEX)
    val trimmedGrep = grep.trim()

    if (trimmedGrep.isNotEmpty()) {
        val matcher: (String) -> Boolean = if (trimmedGrep.length >= 2 && trimmedGrep.startsWith('/')) {
            val lastSlash = trimmedGrep.lastIndexOf('/')
            if (lastSlash > 0) {
                val pattern = trimmedGrep.substring(1, lastSlash)
                val rawFlags = trimmedGrep.substring(lastSlash + 1)
                val options = mutableSetOf<RegexOption>()
                if ('i' in rawFlags) options += RegexOption.IGNORE_CASE
                if ('m' in rawFlags) options += RegexOption.MULTILINE
                val regex = runCatching { Regex(pattern, options) }.getOrElse { err ->
                    return JSONObject()
                        .put("error", "invalid_regex")
                        .put("message", err.message ?: "Invalid regex")
                }
                val matchRegex: (String) -> Boolean = { line -> regex.containsMatchIn(line) }
                matchRegex
            } else {
                { line -> line.contains(trimmedGrep, ignoreCase = true) }
            }
        } else {
            { line -> line.contains(trimmedGrep, ignoreCase = true) }
        }

        val matchIndices = ArrayList<Int>()
        for (i in lines.indices) {
            if (matcher(lines[i])) matchIndices += i
        }
        val ranges = ArrayList<IntArray>()
        for (idx in matchIndices) {
            val start = (idx - 1).coerceAtLeast(0)
            val end = (idx + 1).coerceAtMost(lines.lastIndex)
            if (ranges.isNotEmpty() && start <= ranges.last()[1] + 1) {
                if (end > ranges.last()[1]) ranges.last()[1] = end
            } else {
                ranges += intArrayOf(start, end)
            }
        }
        val formatted = ranges.joinToString("\n---\n") { range ->
            (range[0]..range[1]).joinToString("\n") { ln -> "${ln + 1}: ${lines[ln]}" }
        }
        val start = safeOffset.coerceAtMost(formatted.length)
        val end = (start + safeLimit).coerceAtMost(formatted.length)
        return JSONObject()
            .put("mode", "grep")
            .put("totalChars", text.length)
            .put("totalLines", lines.size)
            .put("matchedLines", matchIndices.size)
            .put("matchedChars", formatted.length)
            .put("offset", safeOffset)
            .put("limit", safeLimit)
            .put("hasMore", end < formatted.length)
            .put("nextOffset", end)
            .put("content", formatted.substring(start, end))
    }

    val start = safeOffset.coerceAtMost(text.length)
    val end = (start + safeLimit).coerceAtMost(text.length)
    return JSONObject()
        .put("mode", "slice")
        .put("totalChars", text.length)
        .put("totalLines", lines.size)
        .put("offset", safeOffset)
        .put("limit", safeLimit)
        .put("hasMore", end < text.length)
        .put("nextOffset", end)
        .put("content", text.substring(start, end))
}

class DevToolsAgentTools(
    private val bridge: DevToolsPageBridge,
    private val visionEnabled: Boolean = false,
    private val imageStore: SessionImageStore? = null,
    private val sessionKey: String = "",
) : AgentToolExecutor {
    private val hasVisionTools: Boolean
        get() = visionEnabled && imageStore != null && sessionKey.isNotBlank()

    override val specs: List<ToolSpec> = buildList {
        add(
        ToolSpec(
            name = "get_page_state",
            description = "Return compact overview of the current page: URL, title, viewport, selected element, DOM node count, cookie/storage key names, script and frame counts.",
            parametersSchema = JSONObject()
                .put("type", "object")
                .put("properties", JSONObject())
                .put("additionalProperties", false),
        ),
        )
        add(
        ToolSpec(
            name = "query_dom",
            description = "Inspect the DOM in tree, search, or detail mode.",
            parametersSchema = JSONObject()
                .put("type", "object")
                .put(
                    "properties",
                    JSONObject()
                        .put("mode", enumProp("tree", "search", "detail"))
                        .put("selector", stringProp("Optional CSS selector; defaults to selected element or body."))
                        .put("text", stringProp("Case-insensitive text filter for search mode."))
                        .put("depth", intProp("Tree depth (1..6, default 3)."))
                        .put(
                            "styles",
                            JSONObject()
                                .put("type", "array")
                                .put("items", JSONObject().put("type", "string"))
                                .put("description", "Additional CSS properties for detail mode."),
                        )
                        .put("offset", intProp("Result offset for search mode."))
                        .put("limit", intProp("Page size (tree maxChildren 1..40, search limit 1..50).")),
                )
                .put("required", JSONArray().put("mode")),
        ),
        )
        add(
        ToolSpec(
            name = "read_content",
            description = "Read element HTML, full page source, network body, or inline script with pagination and optional grep.",
            parametersSchema = JSONObject()
                .put("type", "object")
                .put(
                    "properties",
                    JSONObject()
                        .put("target", enumProp("element_html", "page_source", "network_body", "inline_script"))
                        .put("id_or_selector", stringProp("CSS selector, network id, script index, or 'list' for inline_script."))
                        .put("part", enumProp("response", "request"))
                        .put("grep", stringProp("Case-insensitive literal or /pattern/flags line filter with 1-line context."))
                        .put("offset", intProp("Character offset (or script index offset when listing scripts)."))
                        .put("limit", intProp("Character limit (200..10000, default 4000).")),
                )
                .put("required", JSONArray().put("target")),
        ),
        )
        add(
        ToolSpec(
            name = "get_console_logs",
            description = "Filter and paginate console logs captured for the current tab.",
            parametersSchema = JSONObject()
                .put("type", "object")
                .put(
                    "properties",
                    JSONObject()
                        .put("level", enumProp("all", "log", "info", "warn", "error"))
                        .put("query", stringProp("Case-insensitive substring match on message or source."))
                        .put("offset", intProp("Result offset."))
                        .put("limit", intProp("Page size (1..100, default 30).")),
                ),
        ),
        )
        add(
        ToolSpec(
            name = "get_network_requests",
            description = "Filter and paginate network requests captured for the current tab.",
            parametersSchema = JSONObject()
                .put("type", "object")
                .put(
                    "properties",
                    JSONObject()
                        .put("type", enumProp("all", "fetch", "xhr", "fetch_xhr", "doc", "js", "css", "img", "media", "font", "other"))
                        .put("status", enumProp("all", "failed", "4xx", "5xx"))
                        .put("query", stringProp("Case-insensitive substring match on URL or method."))
                        .put("offset", intProp("Result offset."))
                        .put("limit", intProp("Page size (1..100, default 30).")),
                ),
        ),
        )
        add(
        ToolSpec(
            name = "read_storage",
            description = "Read localStorage, sessionStorage, or cookies with automatic sensitive value masking.",
            parametersSchema = JSONObject()
                .put("type", "object")
                .put(
                    "properties",
                    JSONObject()
                        .put("kind", enumProp("local", "session", "cookies"))
                        .put("query", stringProp("Optional case-insensitive filter."))
                        .put("key", stringProp("Optional exact key to read unmasked."))
                        .put("include_sensitive", JSONObject().put("type", "boolean").put("description", "Return unmasked sensitive values when explicitly needed."))
                        .put("offset", intProp("Result offset."))
                        .put("limit", intProp("Page size (1..100, default 30).")),
                )
                .put("required", JSONArray().put("kind")),
        ),
        )
        add(
        ToolSpec(
            name = "highlight_element",
            description = "Scroll an element into view and briefly highlight it on the page.",
            parametersSchema = JSONObject()
                .put("type", "object")
                .put(
                    "properties",
                    JSONObject().put("selector", stringProp("CSS selector to highlight.")),
                )
                .put("required", JSONArray().put("selector")),
        ),
        )
        add(
        ToolSpec(
            name = "eval_js",
            description = "Execute JavaScript (supports expressions, statements, async/await, $0, $, $$) in the page context. Requires user approval.",
            parametersSchema = JSONObject()
                .put("type", "object")
                .put(
                    "properties",
                    JSONObject()
                        .put("code", stringProp("JavaScript expression or statements to execute."))
                        .put("reason", stringProp("Short explanation of why this script needs to run."))
                        .put("timeout_ms", intProp("Execution timeout in ms (100..30000, default 5000).")),
                )
                .put("required", JSONArray().put("code").put("reason")),
            requiresApproval = true,
        ),
        )
        add(
        ToolSpec(
            name = "load_guide",
            description = "Load a focused debugging guide by topic.",
            parametersSchema = JSONObject()
                .put("type", "object")
                .put(
                    "properties",
                    JSONObject().put(
                        "topic",
                        JSONObject()
                            .put("type", "string")
                            .put("enum", JSONArray(DevToolsAgentPrompts.GUIDE_TOPICS)),
                    ),
                )
                .put("required", JSONArray().put("topic")),
        ),
        )
        if (hasVisionTools) {
            add(
                ToolSpec(
                    name = "capture_page_screenshot",
                    description = "Capture the live rendered webpage viewport as an image, optionally scrolling and cropping around a CSS selector.",
                    parametersSchema = JSONObject()
                        .put("type", "object")
                        .put(
                            "properties",
                            JSONObject()
                                .put("selector", stringProp("Optional CSS selector to scroll into view and crop around."))
                                .put("scroll_to", enumProp("keep", "top", "middle", "bottom")),
                        ),
                ),
            )
            add(
                ToolSpec(
                    name = "inspect_page_image",
                    description = "List visible page images (img, svg, canvas, CSS background) or read a specific image by selector or URL for visual inspection.",
                    parametersSchema = JSONObject()
                        .put("type", "object")
                        .put(
                            "properties",
                            JSONObject()
                                .put("mode", enumProp("list", "read"))
                                .put("selector", stringProp("CSS selector of the image element (for read mode)."))
                                .put("url", stringProp("Direct image URL, data URI, or blob URL (for read mode)."))
                                .put("offset", intProp("Result offset (for list mode)."))
                                .put("limit", intProp("Page size 1..50 (for list mode, default 20).")),
                        )
                        .put("required", JSONArray().put("mode")),
                ),
            )
        }
    }

    suspend fun buildUserContextHeader(
        previousUrl: String,
        attachedSelector: String?,
    ): Pair<String, String> {
        val overview = runCatching {
            decodeJsJsonObject(bridge.evaluateJs("window.__yuukaDevToolsAi ? window.__yuukaDevToolsAi.pageOverview() : null"))
        }.getOrNull()
        val currentUrl = overview?.optString("url")?.takeIf { it.isNotBlank() } ?: bridge.tabUrl()
        val title = overview?.optString("title")?.takeIf { it.isNotBlank() } ?: bridge.tabTitle()

        val tabLogs = bridge.consoleLogs().filter { it.tabId == bridge.tabId }
        val errCount = tabLogs.count { it.level.equals("error", ignoreCase = true) }
        val warnCount = tabLogs.count { it.level.equals("warn", ignoreCase = true) }
        val failedNetCount = bridge.networkEntries().count { entry ->
            entry.tabId == bridge.tabId && entry.status != null && (entry.status == 0 || entry.status >= 400)
        }

        val cleanSelector = attachedSelector?.trim().orEmpty()
        if (previousUrl.isNotBlank() && previousUrl == currentUrl && cleanSelector.isEmpty()) {
            return "[Context unchanged | url=$currentUrl | errs=$errCount | warns=$warnCount | failedNet=$failedNetCount]" to currentUrl
        }

        val lines = ArrayList<String>(8)
        lines += "[Page Context]"
        lines += "URL: $currentUrl"
        val ready = overview?.optString("readyState")?.takeIf { it.isNotBlank() }
        lines += if (ready != null) "Title: $title | Ready: $ready" else "Title: $title"
        overview?.optJSONObject("viewport")?.let { vp ->
            val nodes = overview.optInt("domNodes", 0)
            lines += "Viewport: ${vp.optInt("w")}x${vp.optInt("h")} dpr=${vp.optDouble("dpr", 1.0)} scroll=${vp.optInt("scrollY")}/${vp.optInt("scrollH")} | Nodes: $nodes"
        }
        lines += "Console: $errCount errors, $warnCount warnings | Network failed: $failedNetCount"
        val selectedLabel = if (cleanSelector.isNotEmpty()) {
            cleanSelector
        } else {
            overview?.optJSONObject("selected")?.let { sel ->
                "${sel.optString("label")} (${sel.optString("selector")}) ${sel.optInt("w")}x${sel.optInt("h")}"
            }
        }
        if (!selectedLabel.isNullOrBlank()) {
            lines += "Selected: $selectedLabel"
        }
        val plugins = bridge.enabledPluginIds().sorted()
        val scripts = bridge.matchedUserscriptNames(currentUrl)
        lines += "Plugins: ${plugins.joinToString(",").ifEmpty { "none" }} | Userscripts: ${scripts.joinToString(",").ifEmpty { "none" }}"
        return lines.joinToString("\n") to currentUrl
    }

    override suspend fun execute(call: ToolCall): ToolExecutionResult {
        val startNs = System.nanoTime()
        val result = try {
            val args = if (call.argumentsJson.isBlank()) JSONObject() else JSONObject(call.argumentsJson)
            when (call.name) {
                "get_page_state" -> execPageState()
                "query_dom" -> execQueryDom(args)
                "read_content" -> execReadContent(args)
                "get_console_logs" -> execConsoleLogs(args)
                "get_network_requests" -> execNetworkRequests(args)
                "read_storage" -> execReadStorage(args)
                "highlight_element" -> execHighlight(args)
                "eval_js" -> execEvalJs(args)
                "load_guide" -> execLoadGuide(args)
                "capture_page_screenshot" -> if (hasVisionTools) execCaptureScreenshot(args) else {
                    ToolExecutionResult("Vision tools are disabled for this model", isError = true)
                }
                "inspect_page_image" -> if (hasVisionTools) execInspectImage(args) else {
                    ToolExecutionResult("Vision tools are disabled for this model", isError = true)
                }
                else -> ToolExecutionResult("Unknown tool: ${call.name}", isError = true)
            }
        } catch (err: Throwable) {
            ToolExecutionResult(err.message ?: err::class.simpleName ?: "Tool execution failed", isError = true)
        }
        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
        return result.copy(durationMs = elapsedMs)
    }

    private suspend fun execPageState(): ToolExecutionResult {
        val raw = bridge.evaluateJs("window.__yuukaDevToolsAi ? window.__yuukaDevToolsAi.pageOverview() : null")
        val decoded = decodeJsString(raw)
        if (decoded != null) return ToolExecutionResult(decoded)
        val fallback = JSONObject()
            .put("url", bridge.tabUrl())
            .put("title", bridge.tabTitle())
            .put("note", "runtime_unavailable")
        return ToolExecutionResult(fallback.toString())
    }

    private suspend fun execQueryDom(args: JSONObject): ToolExecutionResult {
        val mode = args.optString("mode").trim().lowercase(Locale.US)
        val selector = args.optString("selector", "")
        val script = when (mode) {
            "tree" -> {
                val depth = args.optInt("depth", 3).coerceIn(1, 6)
                val maxChildren = args.optInt("limit", 18).coerceIn(1, 40)
                "window.__yuukaDevToolsAi ? window.__yuukaDevToolsAi.domTree(${JSONObject.quote(selector)}, $depth, $maxChildren) : null"
            }
            "search" -> {
                val text = args.optString("text", "")
                val offset = args.optInt("offset", 0).coerceAtLeast(0)
                val limit = args.optInt("limit", 20).coerceIn(1, 50)
                "window.__yuukaDevToolsAi ? window.__yuukaDevToolsAi.domSearch(${JSONObject.quote(selector)}, ${JSONObject.quote(text)}, $offset, $limit) : null"
            }
            "detail" -> {
                val stylesJson = args.optJSONArray("styles")?.toString().orEmpty()
                "window.__yuukaDevToolsAi ? window.__yuukaDevToolsAi.domDetail(${JSONObject.quote(selector)}, ${JSONObject.quote(stylesJson)}) : null"
            }
            else -> return ToolExecutionResult("Invalid query_dom mode: $mode (expected tree, search, or detail)", isError = true)
        }
        return runRuntimeJson(script)
    }

    private suspend fun execReadContent(args: JSONObject): ToolExecutionResult {
        val target = args.optString("target").trim().lowercase(Locale.US)
        val idOrSelector = args.optString("id_or_selector", "")
        val part = args.optString("part", "response").trim().lowercase(Locale.US)
            .let { if (it == "request") "request" else "response" }
        val grep = args.optString("grep", "")
        val offset = args.optInt("offset", 0).coerceAtLeast(0)
        val limit = args.optInt("limit", 4000).coerceIn(200, 10000)

        if (target == "network_body") {
            return execReadNetworkBody(idOrSelector.trim(), part, grep, offset, limit)
        }
        val script = "window.__yuukaDevToolsAi ? window.__yuukaDevToolsAi.readSlice(" +
            "${JSONObject.quote(target)}, ${JSONObject.quote(idOrSelector)}, ${JSONObject.quote(part)}, " +
            "$offset, $limit, ${JSONObject.quote(grep)}) : null"
        return runRuntimeJson(script)
    }

    private suspend fun execReadNetworkBody(
        rawId: String,
        part: String,
        grep: String,
        offset: Int,
        limit: Int,
    ): ToolExecutionResult {
        if (rawId.isEmpty()) {
            return ToolExecutionResult("id_or_selector is required for network_body", isError = true)
        }
        val entry = bridge.networkEntries().firstOrNull { candidate ->
            candidate.tabId == bridge.tabId &&
                (candidate.id == rawId || bridge.inPageNetworkId(candidate.id) == rawId)
        }
        val inPageId = bridge.inPageNetworkId(rawId)?.takeIf { it.isNotBlank() }
            ?: entry?.let { bridge.inPageNetworkId(it.id) }?.takeIf { it.isNotBlank() }
            ?: rawId

        val script = "window.__yuukaDevToolsAi ? window.__yuukaDevToolsAi.readSlice(" +
            "'network_body', ${JSONObject.quote(inPageId)}, ${JSONObject.quote(part)}, " +
            "$offset, $limit, ${JSONObject.quote(grep)}) : null"
        val decoded = decodeJsString(bridge.evaluateJs(script))
        if (decoded != null) {
            val obj = runCatching { JSONObject(decoded) }.getOrNull()
            if (obj == null) return ToolExecutionResult(decoded)
            if (obj.optString("error") != "not_in_buffer") {
                return ToolExecutionResult(obj.toString(), isError = obj.has("error"))
            }
        }

        if (entry != null) {
            val fallbackBody = if (part == "request") entry.requestBody else entry.responsePreview
            if (fallbackBody.isNotEmpty()) {
                val sliced = sliceText(fallbackBody, grep, offset, limit)
                    .put("source", "fallback_preview")
                    .put("note", "(fallback preview)")
                return ToolExecutionResult(sliced.toString(), isError = sliced.has("error"))
            }
        }
        return ToolExecutionResult("Network body not in buffer: $rawId", isError = true)
    }

    private fun execConsoleLogs(args: JSONObject): ToolExecutionResult {
        val out = filterConsoleLogs(
            logs = bridge.consoleLogs(),
            tabId = bridge.tabId,
            level = args.optString("level", "all"),
            query = args.optString("query", ""),
            offset = args.optInt("offset", 0),
            limit = args.optInt("limit", 30),
        )
        return ToolExecutionResult(out.toString())
    }

    private fun execNetworkRequests(args: JSONObject): ToolExecutionResult {
        val tabEntries = bridge.networkEntries().filter { it.tabId == bridge.tabId }
        val out = filterNetworkEntries(
            entries = tabEntries,
            inPageIdOf = bridge::inPageNetworkId,
            type = args.optString("type", "all"),
            statusFilter = args.optString("status", "all"),
            query = args.optString("query", ""),
            offset = args.optInt("offset", 0),
            limit = args.optInt("limit", 30),
        )
        return ToolExecutionResult(out.toString())
    }

    private suspend fun execReadStorage(args: JSONObject): ToolExecutionResult {
        val kind = args.optString("kind").trim().lowercase(Locale.US)
        val query = args.optString("query", "")
        val key = args.optString("key", "")
        val includeSensitive = args.optBoolean("include_sensitive", false)
        val offset = args.optInt("offset", 0).coerceAtLeast(0)
        val limit = args.optInt("limit", 30).coerceIn(1, 100)
        val exactKeyRequested = key.isNotEmpty()

        if (kind == "cookies") {
            val rawCookies = bridge.cookiesForUrl(bridge.tabUrl()).ifEmpty { readDocumentCookiesFallback() }
            val needle = query.lowercase(Locale.US)
            val filtered = rawCookies.filter { (k, v) ->
                when {
                    exactKeyRequested -> k == key
                    needle.isNotEmpty() -> k.lowercase(Locale.US).contains(needle) || v.lowercase(Locale.US).contains(needle)
                    else -> true
                }
            }.sortedBy { it.first }
            val page = filtered.drop(offset).take(limit)
            val items = JSONArray()
            for ((k, v) in page) {
                items.put(
                    JSONObject()
                        .put("k", k)
                        .put("v", maskSensitiveStorageValue(k, v, includeSensitive, exactKeyRequested)),
                )
            }
            return ToolExecutionResult(
                JSONObject()
                    .put("kind", "cookies")
                    .put("total", filtered.size)
                    .put("offset", offset)
                    .put("limit", limit)
                    .put("hasMore", offset + page.size < filtered.size)
                    .put("items", items)
                    .toString(),
            )
        }

        if (kind != "local" && kind != "session") {
            return ToolExecutionResult("Invalid storage kind: $kind (expected local, session, or cookies)", isError = true)
        }

        val script = "window.__yuukaDevToolsAi ? window.__yuukaDevToolsAi.readStorage(" +
            "${JSONObject.quote(kind)}, ${JSONObject.quote(query)}, ${JSONObject.quote(key)}, $offset, $limit) : null"
        val decoded = decodeJsString(bridge.evaluateJs(script))
            ?: return ToolExecutionResult("DevTools AI runtime unavailable", isError = true)
        val obj = runCatching { JSONObject(decoded) }.getOrNull()
            ?: return ToolExecutionResult("Invalid storage response", isError = true)
        if (obj.has("error")) {
            return ToolExecutionResult(obj.toString(), isError = true)
        }
        val items = obj.optJSONArray("items") ?: JSONArray()
        for (i in 0 until items.length()) {
            val row = items.optJSONObject(i) ?: continue
            val k = row.optString("k")
            val v = row.optString("v")
            row.put("v", maskSensitiveStorageValue(k, v, includeSensitive, exactKeyRequested))
        }
        obj.put("kind", kind)
        return ToolExecutionResult(obj.toString())
    }

    private suspend fun readDocumentCookiesFallback(): List<Pair<String, String>> {
        val raw = decodeJsString(bridge.evaluateJs("document.cookie || ''")).orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split(';').mapNotNull { segment ->
            val trimmed = segment.trim()
            if (trimmed.isEmpty()) return@mapNotNull null
            val eq = trimmed.indexOf('=')
            if (eq >= 0) {
                trimmed.substring(0, eq).trim() to trimmed.substring(eq + 1).trim()
            } else {
                trimmed to ""
            }
        }
    }

    private suspend fun execHighlight(args: JSONObject): ToolExecutionResult {
        val selector = args.optString("selector").trim()
        if (selector.isEmpty()) {
            return ToolExecutionResult("selector is required", isError = true)
        }
        val raw = bridge.evaluateJs(
            "window.__yuukaDevToolsAi ? window.__yuukaDevToolsAi.highlightSelector(${JSONObject.quote(selector)}) : false",
        )
        val highlighted = decodeJsString(raw)?.trim().equals("true", ignoreCase = true)
        return ToolExecutionResult(
            JSONObject()
                .put("highlighted", highlighted)
                .put("selector", selector)
                .toString(),
            isError = !highlighted,
        )
    }

    private suspend fun execEvalJs(args: JSONObject): ToolExecutionResult {
        val code = args.optString("code")
        if (code.isBlank()) {
            return ToolExecutionResult("code is required", isError = true)
        }
        val timeoutMs = args.optLong("timeout_ms", 5000L).coerceIn(100L, 30000L)
        val raw = bridge.evaluateAsync(code, timeoutMs)
        val obj = decodeJsJsonObject(raw)
        return if (obj != null && obj.has("ok")) {
            ToolExecutionResult(
                output = obj.optString("value"),
                isError = !obj.optBoolean("ok", false),
            )
        } else {
            ToolExecutionResult(decodeJsString(raw) ?: raw)
        }
    }

    private fun execLoadGuide(args: JSONObject): ToolExecutionResult {
        val topic = args.optString("topic").trim()
        val content = DevToolsAgentPrompts.loadGuide(topic)
            ?: return ToolExecutionResult(
                "Unknown guide topic: $topic. Available: ${DevToolsAgentPrompts.GUIDE_TOPICS.joinToString(", ")}",
                isError = true,
            )
        return ToolExecutionResult(content)
    }

    private suspend fun execCaptureScreenshot(args: JSONObject): ToolExecutionResult {
        val store = imageStore ?: return ToolExecutionResult("Image store unavailable", isError = true)
        val selector = args.optString("selector").trim()
        val scrollTo = args.optString("scroll_to", "keep").trim().lowercase(Locale.US)
        if (scrollTo != "keep" && selector.isEmpty()) {
            val scrollExpr = when (scrollTo) {
                "top" -> "window.scrollTo(0, 0)"
                "middle" -> "window.scrollTo(0, Math.max(0, (document.documentElement.scrollHeight - window.innerHeight) / 2))"
                "bottom" -> "window.scrollTo(0, Math.max(0, document.documentElement.scrollHeight - window.innerHeight))"
                else -> null
            }
            if (scrollExpr != null) {
                bridge.evaluateJs(scrollExpr)
                delay(120L)
            }
        }
        val cropInfo = if (selector.isNotEmpty()) {
            val rectObj = decodeJsJsonObject(
                bridge.evaluateJs(
                    "window.__yuukaDevToolsAi ? window.__yuukaDevToolsAi.elementViewportRect(${JSONObject.quote(selector)}, true) : null",
                ),
            )
            if (rectObj == null || !rectObj.optBoolean("found", false)) {
                return ToolExecutionResult("Element not found for screenshot: $selector", isError = true)
            }
            delay(120L)
            rectObj
        } else {
            null
        }
        val fullBitmap = bridge.captureViewportBitmap(SessionImageStore.MAX_EDGE_PX)
            ?: return ToolExecutionResult("Unable to capture page screenshot", isError = true)
        val cropped = if (cropInfo != null) cropBitmapToElement(fullBitmap, cropInfo) else null
        val targetBitmap = cropped ?: fullBitmap
        return try {
            val label = if (selector.isNotEmpty()) "screenshot:$selector" else "screenshot:viewport"
            val attachment = store.saveBitmap(
                sessionKey = sessionKey,
                bitmap = targetBitmap,
                source = AgentImageSource.PageScreenshot,
                label = label,
                sourceUrl = bridge.tabUrl(),
            )
            val meta = JSONObject()
                .put("url", bridge.tabUrl())
                .put("width", attachment.width)
                .put("height", attachment.height)
                .put("cropped", cropped != null)
                .apply {
                    if (selector.isNotEmpty()) put("selector", selector)
                }
            ToolExecutionResult(output = meta.toString(), images = listOf(attachment))
        } finally {
            if (cropped != null && cropped !== fullBitmap && !cropped.isRecycled) {
                cropped.recycle()
            }
            if (!fullBitmap.isRecycled) {
                fullBitmap.recycle()
            }
        }
    }

    private suspend fun execInspectImage(args: JSONObject): ToolExecutionResult {
        val store = imageStore ?: return ToolExecutionResult("Image store unavailable", isError = true)
        val mode = args.optString("mode").trim().lowercase(Locale.US)
        if (mode == "list") {
            val offset = args.optInt("offset", 0).coerceAtLeast(0)
            val limit = args.optInt("limit", 20).coerceIn(1, 50)
            return runRuntimeJson(
                "window.__yuukaDevToolsAi ? window.__yuukaDevToolsAi.listImages($offset, $limit) : null",
            )
        }
        if (mode != "read") {
            return ToolExecutionResult("Invalid inspect_page_image mode: $mode (expected list or read)", isError = true)
        }

        val selector = args.optString("selector").trim()
        val explicitUrl = args.optString("url").trim()
        if (selector.isEmpty() && explicitUrl.isEmpty()) {
            return ToolExecutionResult("selector or url is required for inspect_page_image read mode", isError = true)
        }

        val targetInfo = if (selector.isNotEmpty()) {
            decodeJsJsonObject(
                bridge.evaluateJs(
                    "window.__yuukaDevToolsAi ? window.__yuukaDevToolsAi.inspectImageTarget(${JSONObject.quote(selector)}) : null",
                ),
            )
        } else {
            null
        }
        if (targetInfo != null && targetInfo.has("error") && explicitUrl.isEmpty()) {
            return ToolExecutionResult(targetInfo.toString(), isError = true)
        }

        val targetUrl = explicitUrl.ifBlank { targetInfo?.optString("url").orEmpty().trim() }
        val kind = targetInfo?.optString("kind").orEmpty().ifBlank { "url" }
        val label = targetInfo?.optString("alt")?.takeIf { it.isNotBlank() }
            ?: selector.ifBlank { targetUrl.take(48) }
        val dataUrlFromTarget = targetInfo?.optString("dataUrl").orEmpty().trim()

        var attachment: AgentImageAttachment? = null
        var method = ""

        if (dataUrlFromTarget.startsWith("data:image/", ignoreCase = true)) {
            decodeDataUriBytes(dataUrlFromTarget)?.let { bytes ->
                attachment = runCatching {
                    store.saveEncodedBytes(sessionKey, bytes, AgentImageSource.PageImage, label, targetUrl)
                }.getOrNull()
                if (attachment != null) method = "canvas_data_url"
            }
        }
        if (attachment == null && targetUrl.startsWith("data:image/", ignoreCase = true)) {
            decodeDataUriBytes(targetUrl)?.let { bytes ->
                attachment = runCatching {
                    store.saveEncodedBytes(sessionKey, bytes, AgentImageSource.PageImage, label, "")
                }.getOrNull()
                if (attachment != null) method = "data_uri"
            }
        }
        if (attachment == null && targetUrl.startsWith("blob:", ignoreCase = true)) {
            val rawBlob = bridge.evaluateAsync(
                "window.__yuukaDevToolsAi ? window.__yuukaDevToolsAi.resolveBlobImage(${JSONObject.quote(targetUrl)}, ${SessionImageStore.MAX_EDGE_PX}) : { ok: false, error: 'runtime_unavailable' }",
                8_000L,
            )
            val blobObj = decodeJsJsonObject(rawBlob)
            val valueObj = if (blobObj?.has("ok") == true && blobObj.has("value")) {
                runCatching { JSONObject(blobObj.optString("value")) }.getOrNull()
            } else {
                blobObj
            }
            val dataUrl = valueObj?.optString("dataUrl").orEmpty()
            if (dataUrl.startsWith("data:image/", ignoreCase = true)) {
                decodeDataUriBytes(dataUrl)?.let { bytes ->
                    attachment = runCatching {
                        store.saveEncodedBytes(sessionKey, bytes, AgentImageSource.PageImage, label, targetUrl)
                    }.getOrNull()
                    if (attachment != null) method = "blob_resolve"
                }
            }
        }
        if (attachment == null && (targetUrl.startsWith("https://", ignoreCase = true) || targetUrl.startsWith("http://", ignoreCase = true))) {
            val fetched = bridge.fetchPageImageBytes(targetUrl)
            if (fetched != null) {
                attachment = runCatching {
                    store.saveEncodedBytes(sessionKey, fetched.first, AgentImageSource.PageImage, label, targetUrl)
                }.getOrNull()
                if (attachment != null) method = "http_fetch"
            }
        }
        if (attachment == null && selector.isNotEmpty()) {
            val rectObj = decodeJsJsonObject(
                bridge.evaluateJs(
                    "window.__yuukaDevToolsAi ? window.__yuukaDevToolsAi.elementViewportRect(${JSONObject.quote(selector)}, true) : null",
                ),
            )
            if (rectObj != null && rectObj.optBoolean("found", false)) {
                delay(120L)
                val fullBitmap = bridge.captureViewportBitmap(SessionImageStore.MAX_EDGE_PX)
                if (fullBitmap != null) {
                    val cropped = cropBitmapToElement(fullBitmap, rectObj)
                    val targetBitmap = cropped ?: fullBitmap
                    try {
                        attachment = store.saveBitmap(
                            sessionKey = sessionKey,
                            bitmap = targetBitmap,
                            source = AgentImageSource.PageImage,
                            label = label,
                            sourceUrl = targetUrl,
                        )
                        method = "element_screenshot_fallback"
                    } finally {
                        if (cropped != null && cropped !== fullBitmap && !cropped.isRecycled) {
                            cropped.recycle()
                        }
                        if (!fullBitmap.isRecycled) {
                            fullBitmap.recycle()
                        }
                    }
                }
            }
        }

        val saved = attachment
            ?: return ToolExecutionResult(
                "Unable to read image (selector=$selector, url=${targetUrl.take(120)})",
                isError = true,
            )
        val meta = JSONObject()
            .put("kind", kind)
            .put("method", method)
            .put("selector", selector)
            .put("url", targetUrl.take(300))
            .put("label", saved.label)
            .put("width", saved.width)
            .put("height", saved.height)
        return ToolExecutionResult(output = meta.toString(), images = listOf(saved))
    }

    private fun cropBitmapToElement(bitmap: Bitmap, rectObj: JSONObject): Bitmap? {
        val rect = rectObj.optJSONObject("rect") ?: return null
        val vp = rectObj.optJSONObject("viewport") ?: return null
        val vpW = vp.optDouble("w", 0.0)
        val vpH = vp.optDouble("h", 0.0)
        if (vpW <= 0.0 || vpH <= 0.0) return null
        val scaleX = bitmap.width.toDouble() / vpW
        val scaleY = bitmap.height.toDouble() / vpH
        val margin = 16.0
        val left = ((rect.optDouble("x", 0.0) - margin) * scaleX).toInt().coerceIn(0, bitmap.width - 1)
        val top = ((rect.optDouble("y", 0.0) - margin) * scaleY).toInt().coerceIn(0, bitmap.height - 1)
        val right = ((rect.optDouble("x", 0.0) + rect.optDouble("w", 0.0) + margin) * scaleX)
            .toInt().coerceIn(left + 1, bitmap.width)
        val bottom = ((rect.optDouble("y", 0.0) + rect.optDouble("h", 0.0) + margin) * scaleY)
            .toInt().coerceIn(top + 1, bitmap.height)
        val cropW = right - left
        val cropH = bottom - top
        if (cropW < 4 || cropH < 4) return null
        return runCatching { Bitmap.createBitmap(bitmap, left, top, cropW, cropH) }.getOrNull()
    }

    private fun decodeDataUriBytes(dataUri: String): ByteArray? {
        val commaIdx = dataUri.indexOf(',')
        if (commaIdx < 0) return null
        val header = dataUri.substring(0, commaIdx)
        if (!header.contains(";base64", ignoreCase = true)) return null
        val payload = dataUri.substring(commaIdx + 1).trim()
        return runCatching { Base64.getDecoder().decode(payload) }.getOrNull()
            ?.takeIf { it.isNotEmpty() && it.size <= 16 * 1024 * 1024 }
    }

    private suspend fun runRuntimeJson(script: String): ToolExecutionResult {
        val decoded = decodeJsString(bridge.evaluateJs(script))
            ?: return ToolExecutionResult("DevTools AI runtime unavailable", isError = true)
        val obj = runCatching { JSONObject(decoded) }.getOrNull()
        return ToolExecutionResult(decoded, isError = obj?.has("error") == true)
    }

    private fun decodeJsString(raw: String?): String? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return runCatching {
            when (val token = JSONTokener(raw).nextValue()) {
                is String -> token
                is JSONObject, is JSONArray -> raw
                else -> raw
            }
        }.getOrDefault(raw)
    }

    private fun decodeJsJsonObject(raw: String?): JSONObject? {
        val decoded = decodeJsString(raw) ?: return null
        return runCatching { JSONObject(decoded) }.getOrNull()
    }

    companion object {
        private fun stringProp(description: String): JSONObject =
            JSONObject().put("type", "string").put("description", description)

        private fun intProp(description: String): JSONObject =
            JSONObject().put("type", "integer").put("description", description)

        private fun enumProp(vararg values: String): JSONObject =
            JSONObject().put("type", "string").put("enum", JSONArray(values.toList()))
    }
}
