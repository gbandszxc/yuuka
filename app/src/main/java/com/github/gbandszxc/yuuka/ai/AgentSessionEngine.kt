package com.github.gbandszxc.yuuka.ai

import android.graphics.Bitmap
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AgentSessionState<S>(
    val tabId: String,
    val sessionId: String,
    val messages: List<AgentMessage> = emptyList(),
    val running: Boolean = false,
    val attachedElementLabel: String? = null,
    val attachedElementSelector: String? = null,
    val pendingImages: List<AgentImageAttachment> = emptyList(),
    val totalUsage: AiUsage = AiUsage(),
    val lastPageUrl: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    val title: String = "",
    val extra: S,
) {
    val displayTitle: String
        get() = title.ifBlank {
            messages.firstOrNull { it is AgentMessage.User }
                ?.let { (it as AgentMessage.User).text.trim().lineSequence().firstOrNull().orEmpty() }
                .orEmpty()
        }

    val turnCount: Int
        get() = messages.count { it is AgentMessage.User }
}

data class AgentTabState<S, T>(
    val tabId: String,
    val activeSessionId: String,
    val sessions: List<AgentSessionState<S>>,
    val tabExtra: T,
) {
    val activeSession: AgentSessionState<S>
        get() = sessions.firstOrNull { it.sessionId == activeSessionId } ?: sessions.last()

    fun savedHistory(hasExtraContent: (S) -> Boolean = { false }): List<AgentSessionState<S>> =
        sessions.filter { it.messages.isNotEmpty() || hasExtraContent(it.extra) }
            .sortedByDescending { it.updatedAt }

    fun hasOtherHistory(hasExtraContent: (S) -> Boolean = { false }): Boolean =
        savedHistory(hasExtraContent).any { it.sessionId != activeSession.sessionId }

    fun finalizeSessionStopped(
        sessionId: String,
        onStopExtra: (S) -> S = { it },
    ): AgentTabState<S, T> = updateSession(sessionId) { session ->
        val settled = session.messages.map { msg ->
            if (msg is AgentMessage.Assistant && msg.isStreaming) msg.copy(isStreaming = false) else msg
        }
        session.copy(running = false, messages = settled, extra = onStopExtra(session.extra))
    }

    fun evictedSessionIdsForNewSession(
        hasExtraContent: (S) -> Boolean = { false },
    ): List<String> {
        val current = activeSession
        if (isSessionBlank(current, hasExtraContent)) return emptyList()
        val kept = sessions.filter {
            it.sessionId == current.sessionId || it.messages.isNotEmpty() || hasExtraContent(it.extra)
        }
        if (kept.size < MAX_SESSIONS_PER_TAB) return emptyList()
        val evictCount = kept.size - MAX_SESSIONS_PER_TAB + 1
        return kept.sortedBy { it.updatedAt }.take(evictCount).map { it.sessionId }
    }

    fun startNewSession(
        newSessionId: String,
        now: Long,
        newExtra: S,
        hasExtraContent: (S) -> Boolean = { false },
        onStopExtra: (S) -> S = { it },
    ): AgentTabState<S, T> {
        val current = activeSession
        if (isSessionBlank(current, hasExtraContent)) return this
        val stopped = finalizeSessionStopped(current.sessionId, onStopExtra)
        val kept = stopped.sessions.filter {
            it.sessionId == current.sessionId || it.messages.isNotEmpty() || hasExtraContent(it.extra)
        }
        val trimmed = if (kept.size >= MAX_SESSIONS_PER_TAB) {
            val evictCount = kept.size - MAX_SESSIONS_PER_TAB + 1
            val toEvict = kept.sortedBy { it.updatedAt }.take(evictCount).mapTo(HashSet()) { it.sessionId }
            kept.filterNot { it.sessionId in toEvict }
        } else {
            kept
        }
        val fresh = AgentSessionState(
            tabId = tabId,
            sessionId = newSessionId,
            createdAt = now,
            updatedAt = now,
            extra = newExtra,
        )
        return copy(activeSessionId = newSessionId, sessions = trimmed + fresh)
    }

    fun selectSession(
        targetSessionId: String,
        hasExtraContent: (S) -> Boolean = { false },
    ): AgentTabState<S, T> {
        if (sessions.none { it.sessionId == targetSessionId }) return this
        val kept = sessions.filter {
            it.sessionId == targetSessionId || it.messages.isNotEmpty() || it.running || hasExtraContent(it.extra)
        }
        return copy(activeSessionId = targetSessionId, sessions = kept)
    }

    fun deleteSession(
        targetSessionId: String,
        fallbackSessionId: String,
        now: Long,
        onTabExtraAfterDelete: (T, String) -> T = { extra, _ -> extra },
    ): AgentTabState<S, T>? {
        val remaining = sessions.filterNot { it.sessionId == targetSessionId }
        if (remaining.isEmpty()) return null
        val nextActiveId = if (activeSessionId == targetSessionId) {
            remaining.maxByOrNull { it.updatedAt }?.sessionId ?: fallbackSessionId
        } else {
            activeSessionId
        }
        return copy(
            activeSessionId = nextActiveId,
            sessions = remaining,
            tabExtra = onTabExtraAfterDelete(tabExtra, targetSessionId),
        )
    }

    fun updateSession(
        sessionId: String,
        transform: (AgentSessionState<S>) -> AgentSessionState<S>,
    ): AgentTabState<S, T> {
        val index = sessions.indexOfFirst { it.sessionId == sessionId }
        if (index < 0) return this
        val updated = transform(sessions[index])
        if (updated === sessions[index]) return this
        val next = sessions.toMutableList()
        next[index] = updated
        return copy(sessions = next)
    }

    private fun isSessionBlank(
        session: AgentSessionState<S>,
        hasExtraContent: (S) -> Boolean,
    ): Boolean = session.messages.isEmpty() &&
        !session.running &&
        session.pendingImages.isEmpty() &&
        !hasExtraContent(session.extra)

    companion object {
        const val MAX_SESSIONS_PER_TAB = 20

        fun <S, T> initial(
            tabId: String,
            sessionId: String,
            initialSessionExtra: S,
            initialTabExtra: T,
            now: Long = System.currentTimeMillis(),
        ): AgentTabState<S, T> = AgentTabState(
            tabId = tabId,
            activeSessionId = sessionId,
            sessions = listOf(
                AgentSessionState(
                    tabId = tabId,
                    sessionId = sessionId,
                    createdAt = now,
                    updatedAt = now,
                    extra = initialSessionExtra,
                ),
            ),
            tabExtra = initialTabExtra,
        )
    }
}

data class AgentTurnInput<S, T>(
    val tabId: String,
    val sessionId: String,
    val profile: AiProviderProfile,
    val visionEnabled: Boolean,
    val text: String,
    val pendingImages: List<AgentImageAttachment>,
    val attachedLabel: String?,
    val attachedSelector: String?,
    val previousUrl: String,
    val priorMessages: List<AgentMessage>,
    val sessionExtra: S,
    val tabExtra: T,
    val bridge: WebPageBridge,
    val imageSessionKey: String,
)

data class AgentTurnPlan<S>(
    val systemPrompt: String,
    val toolExecutor: AgentToolExecutor,
    val contextHeader: String,
    val currentUrl: String,
    val requestOptions: AiRequestOptions = AiRequestOptions(),
    val approvalGate: ToolApprovalGate = ToolApprovalGate.AllowAll,
    val onSeedSession: (AgentSessionState<S>) -> AgentSessionState<S> = { it },
    val onTurnCompleted: suspend (List<AgentMessage>) -> Unit = {},
    val onTurnFinally: suspend () -> Unit = {},
)

class AgentSessionEngine<S, T>(
    private val namespace: String,
    private val scope: CoroutineScope,
    private val profileProvider: () -> AiProviderProfile?,
    llmClient: AiStreamTransport,
    private val imageStore: SessionImageStore,
    private val bridgeFactory: (tabId: String) -> WebPageBridge,
    private val initialSessionExtra: () -> S,
    private val initialTabExtra: () -> T,
    private val sessionHasContent: (S) -> Boolean = { false },
    private val onStopSessionExtra: (S) -> S = { it },
    private val onTabExtraAfterSessionDelete: (T, String) -> T = { extra, _ -> extra },
    private val onSessionCancelled: (String) -> Unit = {},
    private val onSessionDeleted: (tabId: String, sessionId: String, previousTab: AgentTabState<S, T>) -> Unit = { _, _, _ -> },
    maxSteps: Int = 12,
) {
    private val loop = AiAgentLoop(llmClient, maxSteps = maxSteps)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val _tabStates = MutableStateFlow<Map<String, AgentTabState<S, T>>>(emptyMap())
    val tabStates: StateFlow<Map<String, AgentTabState<S, T>>> = _tabStates.asStateFlow()

    fun sendMessage(
        tabId: String,
        rawText: String,
        fallbackTitle: (AgentSessionState<S>) -> String = { "" },
        beforeLaunch: (AgentTabState<S, T>, String) -> AgentTabState<S, T> = { tab, _ -> tab },
        prepareTurn: suspend (AgentTurnInput<S, T>) -> AgentTurnPlan<S>,
    ) {
        val text = rawText.trim()
        val profile = profileProvider() ?: return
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
        val capturedSessionExtra = existing.extra
        val capturedTabExtra = tabState.tabExtra
        val visionEnabled = profile.resolvedSupportsVision()
        val now = System.currentTimeMillis()
        val titleSource = text.ifBlank {
            fallbackTitle(existing).ifBlank { pendingImages.firstOrNull()?.label.orEmpty() }
        }
        val computedTitle = existing.title.ifBlank {
            titleSource.lineSequence().firstOrNull().orEmpty().trim().take(80)
        }

        val bridge = bridgeFactory(tabId)
        val imageKey = imageSessionKey(sessionId)

        updateTab(tabId) { current ->
            beforeLaunch(current, sessionId).updateSession(sessionId) { session ->
                session.copy(
                    running = true,
                    attachedElementLabel = null,
                    attachedElementSelector = null,
                    pendingImages = emptyList(),
                    updatedAt = now,
                    title = computedTitle,
                    extra = onStopSessionExtra(session.extra),
                )
            }
        }

        val job = scope.launch {
            var plan: AgentTurnPlan<S>? = null
            try {
                val createdPlan = prepareTurn(
                    AgentTurnInput(
                        tabId = tabId,
                        sessionId = sessionId,
                        profile = profile,
                        visionEnabled = visionEnabled,
                        text = text,
                        pendingImages = pendingImages,
                        attachedLabel = attachedLabel,
                        attachedSelector = attachedSelector,
                        previousUrl = previousUrl,
                        priorMessages = priorMessages,
                        sessionExtra = capturedSessionExtra,
                        tabExtra = capturedTabExtra,
                        bridge = bridge,
                        imageSessionKey = imageKey,
                    ),
                )
                plan = createdPlan
                val userMessage = AgentMessage.User(
                    id = "usr-${UUID.randomUUID()}",
                    text = text,
                    contextHeader = createdPlan.contextHeader,
                    pickedElementLabel = attachedLabel,
                    images = pendingImages,
                )
                val seedMessages = priorMessages + userMessage
                updateSession(tabId, sessionId) { session ->
                    createdPlan.onSeedSession(
                        session.copy(
                            messages = seedMessages,
                            lastPageUrl = createdPlan.currentUrl.ifBlank { session.lastPageUrl },
                            running = true,
                            updatedAt = System.currentTimeMillis(),
                            title = session.title.ifBlank { computedTitle },
                        ),
                    )
                }

                val finalMessages = loop.runTurn(
                    profile = profile,
                    sessionId = sessionId,
                    systemPrompt = createdPlan.systemPrompt,
                    initialMessages = seedMessages,
                    toolExecutor = createdPlan.toolExecutor,
                    requestOptions = createdPlan.requestOptions,
                    approvalGate = createdPlan.approvalGate,
                    onMessagesUpdated = { updated ->
                        updateSession(tabId, sessionId) { session ->
                            session.copy(messages = updated, updatedAt = System.currentTimeMillis())
                        }
                    },
                    onUsageAdded = { delta ->
                        updateSession(tabId, sessionId) { session ->
                            session.copy(totalUsage = session.totalUsage + delta)
                        }
                    },
                )
                createdPlan.onTurnCompleted(finalMessages)
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                plan?.onTurnFinally?.invoke()
                onSessionCancelled(sessionId)
                finalizeStopped(tabId, sessionId)
                activeJobs.remove(sessionId)
            }
        }
        activeJobs[sessionId] = job
    }

    fun cancelRun(tabId: String) {
        val state = _tabStates.value[tabId] ?: return
        val sessionId = state.activeSessionId
        onSessionCancelled(sessionId)
        activeJobs.remove(sessionId)?.cancel()
        finalizeStopped(tabId, sessionId)
    }

    fun attachPickedElement(tabId: String, label: String, selector: String) {
        if (selector.isBlank()) return
        val tabState = ensureTabState(tabId)
        updateSession(tabId, tabState.activeSessionId) {
            it.copy(
                attachedElementLabel = label.ifBlank { selector },
                attachedElementSelector = selector,
            )
        }
    }

    fun clearAttachedElement(tabId: String) {
        val active = _tabStates.value[tabId]?.activeSession ?: return
        updateSession(tabId, active.sessionId) {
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
            updateSession(tabId, sessionId) {
                it.copy(pendingImages = (it.pendingImages + saved).takeLast(MAX_PENDING_IMAGES))
            }
        }
    }

    fun attachPageScreenshot(tabId: String) {
        val tabState = ensureTabState(tabId)
        val sessionId = tabState.activeSessionId
        val bridge = bridgeFactory(tabId)
        scope.launch {
            val bitmap = bridge.captureViewportBitmap(SessionImageStore.MAX_EDGE_PX) ?: return@launch
            try {
                val saved = imageStore.saveBitmap(
                    sessionKey = imageSessionKey(sessionId),
                    bitmap = bitmap,
                    source = AgentImageSource.PageScreenshot,
                    label = "screenshot",
                    sourceUrl = bridge.tabUrl(),
                )
                updateSession(tabId, sessionId) {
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
        updateSession(tabId, active.sessionId) {
            it.copy(pendingImages = it.pendingImages.filterNot { img -> img.id == imageId })
        }
        scope.launch { imageStore.deleteImage(removed) }
    }

    fun startNewSession(tabId: String) {
        val current = _tabStates.value[tabId] ?: return
        val active = current.activeSession
        if (active.messages.isEmpty() &&
            !active.running &&
            active.pendingImages.isEmpty() &&
            !sessionHasContent(active.extra)
        ) {
            return
        }
        if (active.running || activeJobs[active.sessionId]?.isActive == true) {
            onSessionCancelled(active.sessionId)
            activeJobs.remove(active.sessionId)?.cancel()
        }
        val evictedIds = current.evictedSessionIdsForNewSession(sessionHasContent)
        val nextId = newSessionId()
        val now = System.currentTimeMillis()
        _tabStates.update { map ->
            val state = map[tabId] ?: return@update map
            map + (
                tabId to state.startNewSession(
                    newSessionId = nextId,
                    now = now,
                    newExtra = initialSessionExtra(),
                    hasExtraContent = sessionHasContent,
                    onStopExtra = onStopSessionExtra,
                )
                )
        }
        if (evictedIds.isNotEmpty()) {
            imageStore.clearSessions(evictedIds.map(::imageSessionKey))
        }
    }

    fun selectSession(tabId: String, sessionId: String) {
        _tabStates.update { map ->
            val state = map[tabId] ?: return@update map
            map + (tabId to state.selectSession(sessionId, sessionHasContent))
        }
    }

    fun deleteSession(tabId: String, sessionId: String) {
        val previous = _tabStates.value[tabId]
        onSessionCancelled(sessionId)
        activeJobs.remove(sessionId)?.cancel()
        val fallbackId = newSessionId()
        val now = System.currentTimeMillis()
        _tabStates.update { map ->
            val state = map[tabId] ?: return@update map
            val updated = state.deleteSession(sessionId, fallbackId, now, onTabExtraAfterSessionDelete)
            if (updated == null) map - tabId else map + (tabId to updated)
        }
        imageStore.clearSession(imageSessionKey(sessionId))
        if (previous != null) {
            onSessionDeleted(tabId, sessionId, previous)
        }
    }

    fun removeTabs(tabIds: Set<String>) {
        if (tabIds.isEmpty()) return
        val current = _tabStates.value
        val imageKeysToClear = mutableListOf<String>()
        for (id in tabIds) {
            val state = current[id] ?: continue
            for (session in state.sessions) {
                onSessionCancelled(session.sessionId)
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
        for (id in activeJobs.keys.toList()) {
            onSessionCancelled(id)
            activeJobs.remove(id)?.cancel()
        }
    }

    fun ensureTabState(tabId: String): AgentTabState<S, T> {
        var resolved: AgentTabState<S, T>? = null
        val freshId = newSessionId()
        val now = System.currentTimeMillis()
        _tabStates.update { map ->
            val existing = map[tabId]
            if (existing != null) {
                resolved = existing
                map
            } else {
                val created = AgentTabState.initial(
                    tabId = tabId,
                    sessionId = freshId,
                    initialSessionExtra = initialSessionExtra(),
                    initialTabExtra = initialTabExtra(),
                    now = now,
                )
                resolved = created
                map + (tabId to created)
            }
        }
        return requireNotNull(resolved)
    }

    fun findSession(tabId: String, sessionId: String): AgentSessionState<S>? =
        _tabStates.value[tabId]?.sessions?.firstOrNull { it.sessionId == sessionId }

    fun currentTabState(tabId: String): AgentTabState<S, T>? = _tabStates.value[tabId]

    fun updateTab(tabId: String, transform: (AgentTabState<S, T>) -> AgentTabState<S, T>) {
        _tabStates.update { map ->
            val state = map[tabId] ?: return@update map
            val updated = transform(state)
            if (updated === state) map else map + (tabId to updated)
        }
    }

    fun updateSession(
        tabId: String,
        sessionId: String,
        transform: (AgentSessionState<S>) -> AgentSessionState<S>,
    ) {
        updateTab(tabId) { it.updateSession(sessionId, transform) }
    }

    fun imageSessionKey(sessionId: String): String = "${namespace}_$sessionId"

    private fun finalizeStopped(tabId: String, sessionId: String) {
        updateTab(tabId) { it.finalizeSessionStopped(sessionId, onStopSessionExtra) }
    }

    private fun newSessionId(): String = UUID.randomUUID().toString().replace("-", "")

    private companion object {
        const val MAX_PENDING_IMAGES = 6
    }
}
