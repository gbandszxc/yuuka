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

    private val _sessions = MutableStateFlow<Map<String, DevToolsChatSessionState>>(emptyMap())
    val sessions: StateFlow<Map<String, DevToolsChatSessionState>> = _sessions.asStateFlow()

    fun sendMessage(tabId: String, rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty() || activeJobs[tabId]?.isActive == true) return
        val profile = aiConfigs.states.value.activeProfile ?: return

        val existing = _sessions.value[tabId] ?: DevToolsChatSessionState(
            tabId = tabId,
            sessionId = UUID.randomUUID().toString().replace("-", ""),
        )
        val sessionId = existing.sessionId
        val attachedLabel = existing.attachedElementLabel
        val attachedSelector = existing.attachedElementSelector
        val previousUrl = existing.lastPageUrl
        val priorMessages = existing.messages

        val bridge = createPageBridge(tabId)
        val tools = DevToolsAgentTools(bridge)

        updateSession(tabId, existing) {
            it.copy(
                running = true,
                pendingApproval = null,
                attachedElementLabel = null,
                attachedElementSelector = null,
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
                    )
                }

                loop.runTurn(
                    profile = profile,
                    sessionId = sessionId,
                    initialMessages = seedMessages,
                    toolExecutor = tools,
                    approvalModeProvider = {
                        _sessions.value[tabId]?.takeIf { it.sessionId == sessionId }?.approvalMode
                            ?: JsApprovalMode.Ask
                    },
                    onRequestJsApproval = { pending ->
                        requestApproval(tabId, sessionId, pending)
                    },
                    onMessagesUpdated = { updated ->
                        updateIfSessionMatches(tabId, sessionId) {
                            it.copy(messages = updated)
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
                pendingApprovals.remove(tabId)?.cancel()
                updateIfSessionMatches(tabId, sessionId) {
                    it.copy(running = false, pendingApproval = null)
                }
                activeJobs.remove(tabId)
            }
        }
        activeJobs[tabId] = job
    }

    private suspend fun requestApproval(
        tabId: String,
        sessionId: String,
        pending: PendingJsApproval,
    ): JsApprovalDecision {
        val current = _sessions.value[tabId]?.takeIf { it.sessionId == sessionId }
            ?: return JsApprovalDecision.Deny
        if (current.approvalMode == JsApprovalMode.AutoAllowSession) {
            return JsApprovalDecision.AllowSession
        }
        val deferred = CompletableDeferred<JsApprovalDecision>()
        pendingApprovals.put(tabId, deferred)?.cancel()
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
            pendingApprovals.remove(tabId, deferred)
        }
    }

    fun cancelRun(tabId: String) {
        pendingApprovals.remove(tabId)?.cancel()
        activeJobs.remove(tabId)?.cancel()
        _sessions.update { current ->
            val session = current[tabId] ?: return@update current
            current + (tabId to session.copy(running = false, pendingApproval = null))
        }
    }

    fun respondToApproval(tabId: String, toolCallId: String, decision: JsApprovalDecision) {
        val session = _sessions.value[tabId] ?: return
        if (session.pendingApproval?.toolCallId != toolCallId) return
        pendingApprovals[tabId]?.complete(decision)
    }

    fun setApprovalMode(tabId: String, mode: JsApprovalMode) {
        val existing = _sessions.value[tabId] ?: DevToolsChatSessionState(
            tabId = tabId,
            sessionId = UUID.randomUUID().toString().replace("-", ""),
        )
        updateSession(tabId, existing) { it.copy(approvalMode = mode) }
        if (mode == JsApprovalMode.AutoAllowSession && existing.pendingApproval != null) {
            pendingApprovals[tabId]?.complete(JsApprovalDecision.AllowSession)
        }
    }

    fun attachPickedElement(tabId: String, label: String, selector: String) {
        if (selector.isBlank()) return
        val existing = _sessions.value[tabId] ?: DevToolsChatSessionState(
            tabId = tabId,
            sessionId = UUID.randomUUID().toString().replace("-", ""),
        )
        updateSession(tabId, existing) {
            it.copy(
                attachedElementLabel = label.ifBlank { selector },
                attachedElementSelector = selector,
            )
        }
    }

    fun clearAttachedElement(tabId: String) {
        _sessions.update { current ->
            val session = current[tabId] ?: return@update current
            current + (tabId to session.copy(attachedElementLabel = null, attachedElementSelector = null))
        }
    }

    fun clearSession(tabId: String) {
        pendingApprovals.remove(tabId)?.cancel()
        activeJobs.remove(tabId)?.cancel()
        _sessions.update { it - tabId }
    }

    fun removeTabs(tabIds: Set<String>) {
        if (tabIds.isEmpty()) return
        for (id in tabIds) {
            pendingApprovals.remove(id)?.cancel()
            activeJobs.remove(id)?.cancel()
        }
        _sessions.update { it - tabIds }
    }

    fun clearAll() {
        val ids = (_sessions.value.keys + activeJobs.keys + pendingApprovals.keys).toSet()
        removeTabs(ids)
    }

    private fun updateSession(
        tabId: String,
        fallback: DevToolsChatSessionState,
        transform: (DevToolsChatSessionState) -> DevToolsChatSessionState,
    ) {
        _sessions.update { current ->
            val base = current[tabId] ?: fallback
            current + (tabId to transform(base))
        }
    }

    private fun updateIfSessionMatches(
        tabId: String,
        sessionId: String,
        transform: (DevToolsChatSessionState) -> DevToolsChatSessionState,
    ) {
        _sessions.update { current ->
            val existing = current[tabId] ?: return@update current
            if (existing.sessionId != sessionId) return@update current
            current + (tabId to transform(existing))
        }
    }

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
