package com.github.gbandszxc.yuuka.ai.userscript

import com.github.gbandszxc.yuuka.ai.AgentMessage
import com.github.gbandszxc.yuuka.ai.AgentToolExecutor
import com.github.gbandszxc.yuuka.ai.AiModelRole
import com.github.gbandszxc.yuuka.ai.AiProviderProfile
import com.github.gbandszxc.yuuka.ai.AiRequestOptions
import com.github.gbandszxc.yuuka.ai.AiStreamTransport
import com.github.gbandszxc.yuuka.ai.AiUsage
import com.github.gbandszxc.yuuka.ai.DevToolsAgentTools
import com.github.gbandszxc.yuuka.ai.DevToolsPageBridge
import com.github.gbandszxc.yuuka.ai.StreamEvent
import com.github.gbandszxc.yuuka.ai.ToolCall
import com.github.gbandszxc.yuuka.ai.ToolExecutionResult
import com.github.gbandszxc.yuuka.ai.ToolSpec
import com.github.gbandszxc.yuuka.browser.BrowserTabManager
import com.github.gbandszxc.yuuka.browser.DevToolsNetworkEntry
import com.github.gbandszxc.yuuka.data.repository.AiConfigStore
import com.github.gbandszxc.yuuka.data.repository.YuukaRepository
import com.github.gbandszxc.yuuka.plugin.ConsoleLogEntry
import com.github.gbandszxc.yuuka.plugin.PluginHost
import com.github.gbandszxc.yuuka.toInstalledUserscript
import com.github.gbandszxc.yuuka.userscript.InstalledUserscript
import com.github.gbandszxc.yuuka.userscript.UserscriptInstaller
import com.github.gbandszxc.yuuka.userscript.UserscriptMetadataParser
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject

internal class ReadOnlyDevToolsToolExecutor(
    private val delegate: AgentToolExecutor,
) : AgentToolExecutor {
    override val specs: List<ToolSpec> =
        delegate.specs.filter { it.name in AiUserscriptAgent.READ_ONLY_TOOL_NAMES }

    override suspend fun execute(call: ToolCall): ToolExecutionResult {
        if (call.name !in AiUserscriptAgent.READ_ONLY_TOOL_NAMES) {
            return ToolExecutionResult(
                output = "Tool not allowed in userscript agent: ${call.name}",
                isError = true,
            )
        }
        return delegate.execute(call)
    }
}

class AiUserscriptAgent internal constructor(
    private val scope: CoroutineScope,
    private val profileProvider: () -> AiProviderProfile?,
    private val llmClient: AiStreamTransport,
    private val bridgeFactory: (tabId: String) -> DevToolsPageBridge,
    private val scriptLoader: suspend (scriptId: String) -> InstalledUserscript?,
    private val evalPreview: suspend (tabId: String, code: String) -> String,
    private val installer: suspend (sourceCode: String, replacing: InstalledUserscript?) -> Result<InstalledUserscript>,
    private val onInstalledRefresh: () -> Unit = {},
) {
    constructor(
        scope: CoroutineScope,
        aiConfigs: AiConfigStore,
        llmClient: AiStreamTransport,
        bridgeFactory: (tabId: String) -> DevToolsPageBridge,
        scriptLoader: suspend (scriptId: String) -> InstalledUserscript?,
        evalPreview: suspend (tabId: String, code: String) -> String,
        installer: suspend (sourceCode: String, replacing: InstalledUserscript?) -> Result<InstalledUserscript>,
        onInstalledRefresh: () -> Unit = {},
    ) : this(
        scope = scope,
        profileProvider = {
            val state = aiConfigs.states.value
            state.profileFor(AiModelRole.Smart) ?: state.profileFor(AiModelRole.Default)
        },
        llmClient = llmClient,
        bridgeFactory = bridgeFactory,
        scriptLoader = scriptLoader,
        evalPreview = evalPreview,
        installer = installer,
        onInstalledRefresh = onInstalledRefresh,
    )

    constructor(
        scope: CoroutineScope,
        aiConfigs: AiConfigStore,
        llmClient: AiStreamTransport,
        repository: YuukaRepository,
        tabManager: BrowserTabManager,
        pluginHost: PluginHost,
        userscriptInstaller: UserscriptInstaller,
        matchedUserscriptNamesProvider: (String) -> List<String>,
        onInstalledRefresh: () -> Unit = {},
    ) : this(
        scope = scope,
        aiConfigs = aiConfigs,
        llmClient = llmClient,
        bridgeFactory = { tabId ->
            createTabPageBridge(tabId, tabManager, pluginHost, matchedUserscriptNamesProvider)
        },
        scriptLoader = { scriptId -> repository.getUserscript(scriptId)?.toInstalledUserscript() },
        evalPreview = { tabId, code -> tabManager.evaluateDevToolsAsync(tabId, code, PREVIEW_TIMEOUT_MS) },
        installer = { sourceCode, replacing ->
            userscriptInstaller.installFromSource(sourceCode = sourceCode, downloadUrl = null, replacing = replacing)
        },
        onInstalledRefresh = onInstalledRefresh,
    )

    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val _tabStates = MutableStateFlow<Map<String, TabUserscriptAiState>>(emptyMap())
    val tabStates: StateFlow<Map<String, TabUserscriptAiState>> = _tabStates.asStateFlow()

    fun setMode(tabId: String, mode: AiUserscriptMode) {
        updateState(tabId) { current ->
            if (current.mode == mode) current else current.copy(mode = mode, error = null)
        }
    }

    fun setPrompt(tabId: String, prompt: String) {
        updateState(tabId) { current ->
            current.copy(prompt = prompt, error = null)
        }
    }

    fun selectRepairScript(tabId: String, scriptId: String?) {
        updateState(tabId) { current ->
            val changed = current.selectedRepairScriptId != scriptId
            current.copy(
                selectedRepairScriptId = scriptId,
                draft = if (changed) null else current.draft,
                editableCode = if (changed) "" else current.editableCode,
                previewed = if (changed) false else current.previewed,
                previewResult = if (changed) null else current.previewResult,
                installedMessage = null,
                error = null,
            )
        }
    }

    fun updateEditableCode(tabId: String, code: String) {
        updateState(tabId) { current ->
            val reparsed = UserscriptMetadataParser.parse(code)
            val updatedDraft = if (current.draft != null && reparsed != null) {
                current.draft.copy(metadata = reparsed)
            } else {
                current.draft
            }
            current.copy(
                editableCode = code,
                draft = updatedDraft,
                previewed = false,
                previewResult = null,
                installedMessage = null,
                error = null,
            )
        }
    }

    fun openForRepair(tabId: String, scriptId: String) {
        updateState(tabId) { current ->
            val changed = current.selectedRepairScriptId != scriptId
            current.copy(
                mode = AiUserscriptMode.Repair,
                selectedRepairScriptId = scriptId,
                draft = if (changed) null else current.draft,
                editableCode = if (changed) "" else current.editableCode,
                previewed = false,
                previewResult = null,
                installedMessage = null,
                error = null,
            )
        }
    }

    fun generate(tabId: String) {
        if (activeJobs[tabId]?.isActive == true) return
        val profile = profileProvider()
        if (profile == null) {
            updateState(tabId) { it.copy(error = "No AI model configured") }
            return
        }

        val snapshot = ensureState(tabId)
        val prompt = snapshot.prompt.trim()
        val selectedScriptId = snapshot.selectedRepairScriptId
        when (snapshot.mode) {
            AiUserscriptMode.Create -> if (prompt.isEmpty()) {
                updateState(tabId) { it.copy(error = "Enter a script description") }
                return
            }
            AiUserscriptMode.Repair -> if (selectedScriptId.isNullOrBlank()) {
                updateState(tabId) { it.copy(error = "Select a script to repair") }
                return
            }
        }

        val bridge = bridgeFactory(tabId)
        val currentUrl = bridge.tabUrl()
        val currentTitle = bridge.tabTitle()
        val tools = ReadOnlyDevToolsToolExecutor(DevToolsAgentTools(bridge))
        val sessionId = "us_${UUID.randomUUID().toString().replace("-", "")}"

        updateState(tabId) {
            it.copy(
                url = currentUrl,
                isRunning = true,
                statusMessage = STATUS_INSPECTING,
                error = null,
                previewed = false,
                previewResult = null,
                installedMessage = null,
                usage = null,
            )
        }

        lateinit var job: Job
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val existingScript = if (snapshot.mode == AiUserscriptMode.Repair) {
                    updateIfActiveJob(tabId, job) { it.copy(statusMessage = STATUS_LOADING_SCRIPT) }
                    val loaded = scriptLoader(requireNotNull(selectedScriptId))
                    if (loaded == null) {
                        updateIfActiveJob(tabId, job) {
                            it.copy(
                                isRunning = false,
                                statusMessage = "",
                                error = "Selected userscript not found",
                            )
                        }
                        return@launch
                    }
                    loaded
                } else {
                    null
                }

                val systemPrompt = buildSystemPrompt(snapshot.mode)
                val initialUserText = buildUserPrompt(
                    mode = snapshot.mode,
                    url = currentUrl,
                    title = currentTitle,
                    prompt = prompt,
                    existingScript = existingScript,
                )
                val messages = mutableListOf<AgentMessage>(
                    AgentMessage.User(id = nextId("usr"), text = initialUserText),
                )
                var totalUsage: AiUsage? = null

                for (step in 0 until MAX_STEPS) {
                    coroutineContext.ensureActive()
                    updateIfActiveJob(tabId, job) { it.copy(statusMessage = STATUS_GENERATING) }

                    val textBuf = StringBuilder()
                    val reasoningBuf = StringBuilder()
                    val sigBuf = StringBuilder()
                    val toolCalls = mutableListOf<ToolCall>()

                    llmClient.stream(
                        profile = profile,
                        sessionId = sessionId,
                        systemPrompt = systemPrompt,
                        tools = tools.specs,
                        messages = messages.toList(),
                        options = AiRequestOptions(
                            enablePromptCache = false,
                            cacheKeyPrefix = null,
                        ),
                    ) { event ->
                        when (event) {
                            is StreamEvent.TextDelta -> textBuf.append(event.text)
                            is StreamEvent.ReasoningDelta -> reasoningBuf.append(event.text)
                            is StreamEvent.ThinkingSignatureDelta -> sigBuf.append(event.signature)
                            is StreamEvent.ToolCallDelta -> toolCalls.add(event.call)
                            is StreamEvent.Usage -> {
                                totalUsage = (totalUsage ?: AiUsage()) + event.usage
                                val usageSnapshot = totalUsage
                                updateIfActiveJob(tabId, job) { it.copy(usage = usageSnapshot) }
                            }
                            is StreamEvent.Finished -> Unit
                        }
                    }

                    if (toolCalls.isNotEmpty()) {
                        messages.add(
                            AgentMessage.Assistant(
                                id = nextId("asst"),
                                text = textBuf.toString(),
                                reasoning = reasoningBuf.toString(),
                                thinkingSignature = sigBuf.toString(),
                                toolCalls = toolCalls.toList(),
                            ),
                        )
                        for (call in toolCalls) {
                            coroutineContext.ensureActive()
                            updateIfActiveJob(tabId, job) { it.copy(statusMessage = call.name) }
                            val result = try {
                                tools.execute(call)
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (err: Exception) {
                                ToolExecutionResult(
                                    output = err.message ?: err::class.simpleName ?: "Tool error",
                                    isError = true,
                                )
                            }
                            messages.add(
                                AgentMessage.Tool(
                                    id = nextId("tool"),
                                    toolCallId = call.id,
                                    toolName = call.name,
                                    argumentsSummary = call.argumentsJson.take(80),
                                    output = capToolOutput(result.output),
                                    isError = result.isError,
                                    durationMs = result.durationMs,
                                ),
                            )
                        }
                        continue
                    }

                    val rawResponse = textBuf.toString()
                    val extracted = UserscriptCodeExtractor.extractSource(rawResponse)
                    if (extracted == null) {
                        updateIfActiveJob(tabId, job) {
                            it.copy(
                                isRunning = false,
                                statusMessage = "",
                                error = "No valid userscript block in model response",
                                usage = totalUsage,
                            )
                        }
                        return@launch
                    }

                    val finalSource = if (existingScript != null) {
                        UserscriptCodeExtractor.ensureRepairIdentity(extracted, existingScript.metadata)
                    } else {
                        extracted
                    }
                    val metadata = UserscriptCodeExtractor.validate(finalSource).getOrElse { err ->
                        updateIfActiveJob(tabId, job) {
                            it.copy(
                                isRunning = false,
                                statusMessage = "",
                                error = err.message ?: "Generated userscript is invalid",
                                usage = totalUsage,
                            )
                        }
                        return@launch
                    }

                    val draft = GeneratedUserscriptDraft(
                        sourceCode = finalSource,
                        metadata = metadata,
                        summary = UserscriptCodeExtractor.extractSummary(rawResponse),
                        replacingScriptId = existingScript?.id,
                    )
                    updateIfActiveJob(tabId, job) {
                        it.copy(
                            isRunning = false,
                            statusMessage = "",
                            draft = draft,
                            editableCode = finalSource,
                            previewed = false,
                            previewResult = null,
                            installedMessage = null,
                            error = null,
                            usage = totalUsage,
                        )
                    }
                    return@launch
                }

                updateIfActiveJob(tabId, job) {
                    it.copy(
                        isRunning = false,
                        statusMessage = "",
                        error = "Reached inspection step limit ($MAX_STEPS)",
                        usage = totalUsage,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                val msg = err.message?.trim()?.take(400)?.ifBlank { null }
                    ?: err::class.simpleName
                    ?: "Generation failed"
                updateIfActiveJob(tabId, job) {
                    it.copy(
                        isRunning = false,
                        statusMessage = "",
                        error = msg,
                    )
                }
            } finally {
                val removed = activeJobs.remove(tabId, job)
                if (removed) {
                    updateState(tabId) { current ->
                        if (current.isRunning) current.copy(isRunning = false, statusMessage = "") else current
                    }
                }
            }
        }
        activeJobs[tabId] = job
        job.start()
    }

    fun previewOnPage(tabId: String) {
        val snapshot = _tabStates.value[tabId] ?: return
        val code = snapshot.editableCode
        val previewJs = UserscriptCodeExtractor.stripMetadataForPreview(code)
        if (previewJs.isBlank()) {
            updateState(tabId) { it.copy(previewed = false, previewResult = null, error = "Userscript body is empty") }
            return
        }
        updateState(tabId) { it.copy(error = null, previewResult = null) }
        scope.launch {
            val result = try {
                val raw = evalPreview(tabId, previewJs)
                val parsed = runCatching { JSONObject(raw) }.getOrNull()
                if (parsed != null && parsed.has("ok")) {
                    parsed.optBoolean("ok", false) to parsed.optString("value")
                } else {
                    true to raw
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                false to (err.message ?: err::class.simpleName ?: "Preview failed")
            }

            updateState(tabId) { current ->
                if (current.editableCode != code) return@updateState current
                if (result.first) {
                    current.copy(
                        previewed = true,
                        previewResult = result.second.ifBlank { "OK" },
                        error = null,
                    )
                } else {
                    current.copy(
                        previewed = false,
                        previewResult = null,
                        error = result.second.ifBlank { "Preview failed" },
                    )
                }
            }
        }
    }

    fun installDraft(tabId: String) {
        val snapshot = _tabStates.value[tabId] ?: return
        val code = snapshot.editableCode
        val metadata = UserscriptCodeExtractor.validate(code).getOrElse { err ->
            updateState(tabId) { it.copy(installedMessage = null, error = err.message ?: "Invalid userscript") }
            return
        }
        val replacingId = snapshot.draft?.replacingScriptId
        scope.launch {
            val result = try {
                val loaded = replacingId?.let { scriptLoader(it) }
                val replacing = loaded?.takeIf { it.id == metadata.id }
                installer(code, replacing)
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                Result.failure(err)
            }
            result.onSuccess { installed ->
                onInstalledRefresh()
                updateState(tabId) { current ->
                    current.copy(
                        draft = current.draft?.copy(
                            sourceCode = code,
                            metadata = installed.metadata,
                            replacingScriptId = installed.id,
                        ),
                        installedMessage = "${installed.metadata.name} v${installed.metadata.version}",
                        error = null,
                    )
                }
            }.onFailure { err ->
                updateState(tabId) { current ->
                    current.copy(
                        installedMessage = null,
                        error = err.message ?: err::class.simpleName ?: "Install failed",
                    )
                }
            }
        }
    }

    fun cancel(tabId: String) {
        activeJobs.remove(tabId)?.cancel()
        updateState(tabId) { current ->
            current.copy(isRunning = false, statusMessage = "")
        }
    }

    fun clearDraft(tabId: String) {
        updateState(tabId) { current ->
            current.copy(
                draft = null,
                editableCode = "",
                previewed = false,
                previewResult = null,
                installedMessage = null,
                error = null,
            )
        }
    }

    fun removeTabs(tabIds: Set<String>) {
        if (tabIds.isEmpty()) return
        for (id in tabIds) {
            activeJobs.remove(id)?.cancel()
        }
        _tabStates.update { it - tabIds }
    }

    fun clearAll() {
        for (id in activeJobs.keys.toList()) {
            activeJobs.remove(id)?.cancel()
        }
        _tabStates.value = emptyMap()
    }

    private fun ensureState(tabId: String): TabUserscriptAiState {
        var resolved: TabUserscriptAiState? = null
        _tabStates.update { map ->
            val existing = map[tabId]
            if (existing != null) {
                resolved = existing
                map
            } else {
                val created = TabUserscriptAiState(tabId = tabId)
                resolved = created
                map + (tabId to created)
            }
        }
        return requireNotNull(resolved)
    }

    private fun updateState(tabId: String, transform: (TabUserscriptAiState) -> TabUserscriptAiState) {
        _tabStates.update { map ->
            val current = map[tabId] ?: TabUserscriptAiState(tabId = tabId)
            val updated = transform(current)
            if (updated === current && map.containsKey(tabId)) map else map + (tabId to updated)
        }
    }

    private fun updateIfActiveJob(
        tabId: String,
        job: Job,
        transform: (TabUserscriptAiState) -> TabUserscriptAiState,
    ) {
        if (activeJobs[tabId] !== job) return
        updateState(tabId, transform)
    }

    private fun capToolOutput(output: String): String =
        if (output.length <= MAX_TOOL_OUTPUT_CHARS) output
        else output.take(MAX_TOOL_OUTPUT_CHARS) + "\n[truncated]"

    private fun nextId(prefix: String): String = "${prefix}_${UUID.randomUUID().toString().take(8)}"

    companion object {
        val READ_ONLY_TOOL_NAMES: Set<String> = setOf("get_page_state", "query_dom", "read_content")
        const val MAX_STEPS: Int = 6
        const val MAX_TOOL_OUTPUT_CHARS: Int = 12_000
        const val PREVIEW_TIMEOUT_MS: Long = 8_000L

        const val STATUS_INSPECTING = "inspect_page"
        const val STATUS_LOADING_SCRIPT = "loading_script"
        const val STATUS_GENERATING = "generating"

        private fun buildSystemPrompt(mode: AiUserscriptMode): String {
            val modeRules = when (mode) {
                AiUserscriptMode.Create -> """
                    - Set `@namespace yuuka.ai`.
                    - Scope `@match` tightly to the target host/path instead of `*://*/*` unless explicitly asked.
                    - Start at `@version 1.0.0`, use `@run-at document-idle` (or `document-start` only if required).
                    - Prefer `@grant none` unless Tampermonkey GM APIs are strictly required.
                """.trimIndent()
                AiUserscriptMode.Repair -> """
                    - Preserve the existing `@name` and `@namespace` verbatim so installation updates the script in place.
                    - Strictly increment `@version`.
                    - Keep working behavior intact and fix the DOM selector, timing, or runtime defect against the live page.
                """.trimIndent()
            }
            return """
                You are an expert Tampermonkey userscript author inside Yuuka Browser (Android WebView).
                Workflow:
                - You only have read-only inspection tools: get_page_state, query_dom, read_content.
                - Inspect the live DOM before writing selectors. Paginate/grep instead of dumping large HTML.
                - When ready, output a brief 1-2 sentence summary outside the code block and ONE fenced ```javascript block containing a complete `// ==UserScript==` ... `// ==/UserScript==` script.
                Rules:
                $modeRules
                - Write defensive JavaScript: null-check elements, guard duplicate style/listener injection with stable IDs, debounce MutationObserver callbacks, and avoid blocking page scrolling or clicks.
            """.trimIndent()
        }

        private fun buildUserPrompt(
            mode: AiUserscriptMode,
            url: String,
            title: String,
            prompt: String,
            existingScript: InstalledUserscript?,
        ): String = buildString {
            appendLine("Page URL: $url")
            if (title.isNotBlank()) appendLine("Page Title: $title")
            when (mode) {
                AiUserscriptMode.Create -> {
                    appendLine()
                    appendLine("Goal:")
                    append(prompt)
                }
                AiUserscriptMode.Repair -> {
                    val script = requireNotNull(existingScript)
                    appendLine()
                    appendLine("Existing script metadata:")
                    appendLine("- @name: ${script.metadata.name}")
                    appendLine("- @namespace: ${script.metadata.namespace}")
                    appendLine("- @version: ${script.metadata.version}")
                    appendLine("- @match: ${script.metadata.matches.joinToString(", ")}")
                    appendLine("- @run-at: ${script.metadata.runAt.wire}")
                    if (prompt.isNotBlank()) {
                        appendLine()
                        appendLine("Reported issue / symptom:")
                        appendLine(prompt)
                    }
                    appendLine()
                    appendLine("Existing source:")
                    appendLine("```javascript")
                    appendLine(script.sourceCode.trimEnd())
                    append("```")
                }
            }
        }

        private fun createTabPageBridge(
            tabId: String,
            tabManager: BrowserTabManager,
            pluginHost: PluginHost,
            matchedUserscriptNamesProvider: (String) -> List<String>,
        ): DevToolsPageBridge = object : DevToolsPageBridge {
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
        }
    }
}
