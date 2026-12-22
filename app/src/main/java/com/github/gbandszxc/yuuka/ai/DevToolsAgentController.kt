package com.github.gbandszxc.yuuka.ai

import com.github.gbandszxc.yuuka.browser.BrowserTabManager
import com.github.gbandszxc.yuuka.browser.DevToolsNetworkEntry
import com.github.gbandszxc.yuuka.data.repository.AiConfigStore
import com.github.gbandszxc.yuuka.plugin.ConsoleLogEntry
import com.github.gbandszxc.yuuka.plugin.PluginHost
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class DevToolsAgentController(
    private val scope: CoroutineScope,
    private val aiConfigs: AiConfigStore,
    private val llmClient: OkHttpAiLlmClient,
    private val tabManager: BrowserTabManager,
    private val pluginHost: PluginHost,
    private val matchedUserscriptNamesProvider: (String) -> List<String>,
) {
    private val loop = DevToolsAgentLoop(llmClient)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val pendingApprovals = ConcurrentHashMap<String, CompletableDeferred<JsApprovalDecision>>()

    private val _tabStates = MutableStateFlow<Map<String, DevToolsTabAiState>>(emptyMap())
    val tabStates: StateFlow<Map<String, DevToolsTabAiState>> = _tabStates.asStateFlow()

    fun sendMessage(tabId: String, rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty()) return
        val profile = aiConfigs.states.value.activeProfile ?: return

        val tabState = ensureTabState(tabId)
        val existing = tabState.activeSession
        val sessionId = existing.sessionId
        if (activeJobs[sessionId]?.isActive == true) return

        val attachedLabel = existing.attachedElementLabel
        val attachedSelector = existing.attachedElementSelector
        val previousUrl = existing.lastPageUrl
        val priorMessages = existing.messages
        val now = System.currentTimeMillis()
        val computedTitle = existing.title.ifBlank {
            text.lineSequence().firstOrNull().orEmpty().trim().take(80)
        }

        val bridge = createPageBridge(tabId)
        val tools = DevToolsAgentTools(bridge)

        updateIfSessionMatches(tabId, sessionId) {
            it.copy(
                running = true,
                pendingApproval = null,
                attachedElementLabel = null,
                attachedElementSelector = null,
                updatedAt = now,
                title = computedTitle,
            )
        }

        val job = scope.launch {
            try {
                val (contextHeader, currentUrl) = tools.buildUserContextHeader(previousUrl, attachedSelector)
                val userMessage = AgentMessage.User(
                    id = "usr-${UUID.randomUUID()}",
                    text = text,
                    contextHeader = contextHeader,
                    pickedElementLabel = attachedLabel,
                )
                val seedMessages = priorMessages + userMessage
                updateIfSessionMatches(tabId, sessionId) {
                    it.copy(
                        messages = seedMessages,
                        lastPageUrl = currentUrl.ifBlank { it.lastPageUrl },
                        running = true,
                        updatedAt = System.currentTimeMillis(),
                        title = it.title.ifBlank { computedTitle },
                    )
                }

                loop.runTurn(
                    profile = profile,
                    sessionId = sessionId,
                    initialMessages = seedMessages,
                    toolExecutor = tools,
                    approvalModeProvider = {
                        findSession(tabId, sessionId)?.approvalMode ?: JsApprovalMode.Ask
                    },
                    onRequestJsApproval = { pending ->
                        requestApproval(tabId, sessionId, pending)
                    },
                    onMessagesUpdated = { updated ->
                        updateIfSessionMatches(tabId, sessionId) {
                            it.copy(messages = updated, updatedAt = System.currentTimeMillis())
                        }
                    },
                    onUsageAdded = { delta ->
                        updateIfSessionMatches(tabId, sessionId) {
                            it.copy(totalUsage = it.totalUsage + delta)
                        }
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } finally {
                pendingApprovals.remove(sessionId)?.cancel()
                finalizeStopped(tabId, sessionId)
                activeJobs.remove(sessionId)
            }
        }
        activeJobs[sessionId] = job
    }

    private suspend fun requestApproval(
        tabId: String,
        sessionId: String,
        pending: PendingJsApproval,
    ): JsApprovalDecision {
        val current = findSession(tabId, sessionId) ?: return JsApprovalDecision.Deny
        if (current.approvalMode == JsApprovalMode.AutoAllowSession) {
            return JsApprovalDecision.AllowSession
        }
        val deferred = CompletableDeferred<JsApprovalDecision>()
        pendingApprovals.put(sessionId, deferred)?.cancel()
        updateIfSessionMatches(tabId, sessionId) {
            it.copy(pendingApproval = pending)
        }
        return try {
            val decision = deferred.await()
            if (decision == JsApprovalDecision.AllowSession) {
                updateIfSessionMatches(tabId, sessionId) {
                    it.copy(approvalMode = JsApprovalMode.AutoAllowSession, pendingApproval = null)
                }
            } else {
                updateIfSessionMatches(tabId, sessionId) {
                    it.copy(pendingApproval = null)
                }
            }
            decision
        } finally {
            pendingApprovals.remove(sessionId, deferred)
        }
    }

    fun cancelRun(tabId: String) {
        val tabState = _tabStates.value[tabId] ?: return
        val sessionId = tabState.activeSessionId
        pendingApprovals.remove(sessionId)?.cancel()
        activeJobs.remove(sessionId)?.cancel()
        finalizeStopped(tabId, sessionId)
    }

    fun respondToApproval(tabId: String, toolCallId: String, decision: JsApprovalDecision) {
        val active = _tabStates.value[tabId]?.activeSession ?: return
        if (active.pendingApproval?.toolCallId != toolCallId) return
        pendingApprovals[active.sessionId]?.complete(decision)
    }

    fun setApprovalMode(tabId: String, mode: JsApprovalMode) {
        val tabState = ensureTabState(tabId)
        val active = tabState.activeSession
        updateIfSessionMatches(tabId, active.sessionId) { it.copy(approvalMode = mode) }
        if (mode == JsApprovalMode.AutoAllowSession && active.pendingApproval != null) {
            pendingApprovals[active.sessionId]?.complete(JsApprovalDecision.AllowSession)
        }
    }

    fun attachPickedElement(tabId: String, label: String, selector: String) {
        if (selector.isBlank()) return
        val tabState = ensureTabState(tabId)
        val active = tabState.activeSession
        updateIfSessionMatches(tabId, active.sessionId) {
            it.copy(
                attachedElementLabel = label.ifBlank { selector },
                attachedElementSelector = selector,
            )
        }
    }

    fun clearAttachedElement(tabId: String) {
        val active = _tabStates.value[tabId]?.activeSession ?: return
        updateIfSessionMatches(tabId, active.sessionId) {
            it.copy(attachedElementLabel = null, attachedElementSelector = null)
        }
    }

    fun startNewSession(tabId: String) {
        val current = _tabStates.value[tabId] ?: return
        val active = current.activeSession
        if (active.messages.isEmpty() && !active.running) return
        if (active.running || activeJobs[active.sessionId]?.isActive == true) {
            pendingApprovals.remove(active.sessionId)?.cancel()
            activeJobs.remove(active.sessionId)?.cancel()
        }
        val nextId = newSessionId()
        val now = System.currentTimeMillis()
        _tabStates.update { map ->
            val state = map[tabId] ?: return@update map
            map + (tabId to state.startNewSession(nextId, now))
        }
    }

    fun selectSession(tabId: String, sessionId: String) {
        _tabStates.update { map ->
            val state = map[tabId] ?: return@update map
            map + (tabId to state.selectSession(sessionId))
        }
    }

    fun deleteSession(tabId: String, sessionId: String) {
        pendingApprovals.remove(sessionId)?.cancel()
        activeJobs.remove(sessionId)?.cancel()
        val fallbackId = newSessionId()
        val now = System.currentTimeMillis()
        _tabStates.update { map ->
            val state = map[tabId] ?: return@update map
            val updated = state.deleteSession(sessionId, fallbackId, now)
            if (updated == null) map - tabId else map + (tabId to updated)
        }
    }

    fun removeTabs(tabIds: Set<String>) {
        if (tabIds.isEmpty()) return
        val current = _tabStates.value
        for (id in tabIds) {
            val state = current[id] ?: continue
            for (session in state.sessions) {
                pendingApprovals.remove(session.sessionId)?.cancel()
                activeJobs.remove(session.sessionId)?.cancel()
            }
        }
        _tabStates.update { it - tabIds }
    }

    fun clearAll() {
        val ids = _tabStates.value.keys.toSet()
        removeTabs(ids)
        for (id in pendingApprovals.keys.toList()) {
            pendingApprovals.remove(id)?.cancel()
        }
        for (id in activeJobs.keys.toList()) {
            activeJobs.remove(id)?.cancel()
        }
    }

    private fun ensureTabState(tabId: String): DevToolsTabAiState {
        var resolved: DevToolsTabAiState? = null
        val freshId = newSessionId()
        val now = System.currentTimeMillis()
        _tabStates.update { map ->
            val existing = map[tabId]
            if (existing != null) {
                resolved = existing
                map
            } else {
                val created = DevToolsTabAiState.initial(tabId, freshId, now)
                resolved = created
                map + (tabId to created)
            }
        }
        return requireNotNull(resolved)
    }

    private fun findSession(tabId: String, sessionId: String): DevToolsChatSessionState? =
        _tabStates.value[tabId]?.sessions?.firstOrNull { it.sessionId == sessionId }

    private fun finalizeStopped(tabId: String, sessionId: String) {
        _tabStates.update { map ->
            val state = map[tabId] ?: return@update map
            map + (tabId to state.finalizeSessionStopped(sessionId))
        }
    }

    private fun updateIfSessionMatches(
        tabId: String,
        sessionId: String,
        transform: (DevToolsChatSessionState) -> DevToolsChatSessionState,
    ) {
        _tabStates.update { map ->
            val state = map[tabId] ?: return@update map
            val updated = state.updateSession(sessionId, transform)
            if (updated === state) map else map + (tabId to updated)
        }
    }

    private fun newSessionId(): String = UUID.randomUUID().toString().replace("-", "")

    private fun createPageBridge(tabId: String): DevToolsPageBridge = object : DevToolsPageBridge {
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
