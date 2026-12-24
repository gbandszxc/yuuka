package com.github.gbandszxc.yuuka.ai

import android.graphics.Bitmap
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
    private val imageStore: SessionImageStore,
) {
    private val loop = DevToolsAgentLoop(llmClient)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val pendingApprovals = ConcurrentHashMap<String, CompletableDeferred<JsApprovalDecision>>()

    private val _tabStates = MutableStateFlow<Map<String, DevToolsTabAiState>>(emptyMap())
    val tabStates: StateFlow<Map<String, DevToolsTabAiState>> = _tabStates.asStateFlow()

    fun sendMessage(tabId: String, rawText: String) {
        val text = rawText.trim()
        val profile = aiConfigs.states.value.activeProfile ?: return

        val tabState = ensureTabState(tabId)
        val existing = tabState.activeSession
        val sessionId = existing.sessionId
        val pendingImages = existing.pendingImages
        if (text.isEmpty() && pendingImages.isEmpty()) return
        if (activeJobs[sessionId]?.isActive == true) return

        val attachedLabel = existing.attachedElementLabel
        val attachedSelector = existing.attachedElementSelector
        val previousUrl = existing.lastPageUrl
        val priorMessages = existing.messages
        val now = System.currentTimeMillis()
        val titleSource = text.ifBlank { pendingImages.firstOrNull()?.label.orEmpty() }
        val computedTitle = existing.title.ifBlank {
            titleSource.lineSequence().firstOrNull().orEmpty().trim().take(80)
        }
        val visionEnabled = profile.resolvedSupportsVision()

        val bridge = createPageBridge(tabId)
        val tools = DevToolsAgentTools(
            bridge = bridge,
            visionEnabled = visionEnabled,
            imageStore = imageStore,
            sessionKey = imageSessionKey(sessionId),
        )

        updateIfSessionMatches(tabId, sessionId) {
            it.copy(
                running = true,
                pendingApproval = null,
                attachedElementLabel = null,
                attachedElementSelector = null,
                pendingImages = emptyList(),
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
                    images = pendingImages,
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
                    systemPrompt = DevToolsAgentPrompts.systemPrompt(visionEnabled),
                    requestOptions = AiRequestOptions(allowVision = visionEnabled),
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

    fun attachUserImage(tabId: String, bitmap: Bitmap, label: String = "") {
        val tabState = ensureTabState(tabId)
        val sessionId = tabState.activeSessionId
        scope.launch {
            val saved = runCatching {
                imageStore.saveBitmap(
                    sessionKey = imageSessionKey(sessionId),
                    bitmap = bitmap,
                    source = AgentImageSource.UserUpload,
                    label = label.ifBlank { "image" },
                )
            }.getOrNull() ?: return@launch
            updateIfSessionMatches(tabId, sessionId) {
                it.copy(pendingImages = (it.pendingImages + saved).takeLast(MAX_PENDING_IMAGES))
            }
        }
    }

    fun attachPageScreenshot(tabId: String) {
        val tabState = ensureTabState(tabId)
        val sessionId = tabState.activeSessionId
        scope.launch {
            val bitmap = tabManager.captureWebViewBitmap(tabId, SessionImageStore.MAX_EDGE_PX) ?: return@launch
            val pageUrl = tabManager.tabs.value.firstOrNull { it.id == tabId }?.url.orEmpty()
            try {
                val saved = imageStore.saveBitmap(
                    sessionKey = imageSessionKey(sessionId),
                    bitmap = bitmap,
                    source = AgentImageSource.PageScreenshot,
                    label = "screenshot",
                    sourceUrl = pageUrl,
                )
                updateIfSessionMatches(tabId, sessionId) {
                    it.copy(pendingImages = (it.pendingImages + saved).takeLast(MAX_PENDING_IMAGES))
                }
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        }
    }

    fun removePendingImage(tabId: String, imageId: String) {
        val active = _tabStates.value[tabId]?.activeSession ?: return
        val removed = active.pendingImages.firstOrNull { it.id == imageId } ?: return
        updateIfSessionMatches(tabId, active.sessionId) {
            it.copy(pendingImages = it.pendingImages.filterNot { img -> img.id == imageId })
        }
        scope.launch { imageStore.deleteImage(removed) }
    }

    fun startNewSession(tabId: String) {
        val current = _tabStates.value[tabId] ?: return
        val active = current.activeSession
        if (active.messages.isEmpty() && !active.running && active.pendingImages.isEmpty()) return
        if (active.running || activeJobs[active.sessionId]?.isActive == true) {
            pendingApprovals.remove(active.sessionId)?.cancel()
            activeJobs.remove(active.sessionId)?.cancel()
        }
        val evictedIds = current.evictedSessionIdsForNewSession()
        val nextId = newSessionId()
        val now = System.currentTimeMillis()
        _tabStates.update { map ->
            val state = map[tabId] ?: return@update map
            map + (tabId to state.startNewSession(nextId, now))
        }
        if (evictedIds.isNotEmpty()) {
            imageStore.clearSessions(evictedIds.map(::imageSessionKey))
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
        imageStore.clearSession(imageSessionKey(sessionId))
    }

    fun removeTabs(tabIds: Set<String>) {
        if (tabIds.isEmpty()) return
        val current = _tabStates.value
        val imageKeysToClear = mutableListOf<String>()
        for (id in tabIds) {
            val state = current[id] ?: continue
            for (session in state.sessions) {
                pendingApprovals.remove(session.sessionId)?.cancel()
                activeJobs.remove(session.sessionId)?.cancel()
                imageKeysToClear.add(imageSessionKey(session.sessionId))
            }
        }
        _tabStates.update { it - tabIds }
        if (imageKeysToClear.isNotEmpty()) {
            imageStore.clearSessions(imageKeysToClear)
        }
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

        override suspend fun captureViewportBitmap(maxEdge: Int): Bitmap? =
            tabManager.captureWebViewBitmap(tabId, maxEdge)

        override suspend fun fetchPageImageBytes(url: String): Pair<ByteArray, String?>? =
            tabManager.fetchTabImageBytes(tabId, url)

        override suspend fun resolveBlobImageDataUrl(blobUrl: String, maxEdge: Int): String? =
            tabManager.resolveTabBlobImageDataUrl(tabId, blobUrl, maxEdge)
    }

    private fun imageSessionKey(sessionId: String): String = "dt_$sessionId"

    private companion object {
        const val MAX_PENDING_IMAGES = 6
    }
}
