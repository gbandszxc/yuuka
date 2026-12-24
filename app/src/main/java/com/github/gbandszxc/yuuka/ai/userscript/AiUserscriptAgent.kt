package com.github.gbandszxc.yuuka.ai.userscript

import android.graphics.Bitmap
import com.github.gbandszxc.yuuka.ai.AgentImageAttachment
import com.github.gbandszxc.yuuka.ai.AgentImageSource
import com.github.gbandszxc.yuuka.ai.AgentMessage
import com.github.gbandszxc.yuuka.ai.AiModelRole
import com.github.gbandszxc.yuuka.ai.AiProviderProfile
import com.github.gbandszxc.yuuka.ai.AiRequestOptions
import com.github.gbandszxc.yuuka.ai.AiStreamTransport
import com.github.gbandszxc.yuuka.ai.DevToolsAgentLoop
import com.github.gbandszxc.yuuka.ai.DevToolsPageBridge
import com.github.gbandszxc.yuuka.ai.JsApprovalDecision
import com.github.gbandszxc.yuuka.ai.JsApprovalMode
import com.github.gbandszxc.yuuka.ai.SessionImageStore
import com.github.gbandszxc.yuuka.ai.resolvedSupportsVision
import com.github.gbandszxc.yuuka.browser.BrowserTabManager
import com.github.gbandszxc.yuuka.browser.DevToolsNetworkEntry
import com.github.gbandszxc.yuuka.data.repository.AiConfigStore
import com.github.gbandszxc.yuuka.data.repository.YuukaRepository
import com.github.gbandszxc.yuuka.plugin.ConsoleLogEntry
import com.github.gbandszxc.yuuka.plugin.PluginHost
import com.github.gbandszxc.yuuka.toInstalledUserscript
import com.github.gbandszxc.yuuka.userscript.InstalledUserscript
import com.github.gbandszxc.yuuka.userscript.UserscriptInstaller
import com.github.gbandszxc.yuuka.userscript.UserscriptMetadata
import com.github.gbandszxc.yuuka.userscript.UserscriptMetadataParser
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class AiUserscriptAgent internal constructor(
    private val scope: CoroutineScope,
    private val profileProvider: () -> AiProviderProfile?,
    private val llmClient: AiStreamTransport,
    private val imageStore: SessionImageStore,
    private val bridgeFactory: (tabId: String) -> DevToolsPageBridge,
    private val scriptLoader: suspend (scriptId: String) -> InstalledUserscript?,
    private val installer: suspend (sourceCode: String, replacing: InstalledUserscript?) -> Result<InstalledUserscript>,
    private val onInstalledRefresh: () -> Unit = {},
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) {
    constructor(
        scope: CoroutineScope,
        aiConfigs: AiConfigStore,
        llmClient: AiStreamTransport,
        imageStore: SessionImageStore,
        repository: YuukaRepository,
        tabManager: BrowserTabManager,
        pluginHost: PluginHost,
        userscriptInstaller: UserscriptInstaller,
        matchedUserscriptNamesProvider: (String) -> List<String>,
        onInstalledRefresh: () -> Unit = {},
    ) : this(
        scope = scope,
        profileProvider = {
            val state = aiConfigs.states.value
            state.profileFor(AiModelRole.Smart) ?: state.profileFor(AiModelRole.Default)
        },
        llmClient = llmClient,
        imageStore = imageStore,
        bridgeFactory = { tabId ->
            createTabPageBridge(tabId, tabManager, pluginHost, matchedUserscriptNamesProvider)
        },
        scriptLoader = { scriptId -> repository.getUserscript(scriptId)?.toInstalledUserscript() },
        installer = { sourceCode, replacing ->
            userscriptInstaller.installFromSource(sourceCode = sourceCode, downloadUrl = null, replacing = replacing)
        },
        onInstalledRefresh = onInstalledRefresh,
    )

    private val loop = DevToolsAgentLoop(llmClient, maxSteps = MAX_STEPS)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val _tabStates = MutableStateFlow<Map<String, TabUserscriptAiState>>(emptyMap())
    val tabStates: StateFlow<Map<String, TabUserscriptAiState>> = _tabStates.asStateFlow()

    fun sendMessage(tabId: String, rawText: String) {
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
        val repairScriptId = existing.targetRepairScriptId
        val lastInjectedRepairId = existing.lastInjectedRepairScriptId
        val hadActivePreview = tabState.previewActive
        val visionEnabled = profile.resolvedSupportsVision()
        val now = System.currentTimeMillis()
        val titleSource = text.ifBlank {
            existing.targetRepairScriptName ?: pendingImages.firstOrNull()?.label.orEmpty()
        }
        val computedTitle = existing.title.ifBlank {
            titleSource.lineSequence().firstOrNull().orEmpty().trim().take(80)
        }

        val bridge = bridgeFactory(tabId)
        val trialRan = AtomicBoolean(false)

        updateTab(tabId) { current ->
            current.copy(
                previewActive = if (hadActivePreview) false else current.previewActive,
                previewSessionId = if (hadActivePreview) null else current.previewSessionId,
                previewScriptName = if (hadActivePreview) null else current.previewScriptName,
                previewError = null,
            ).updateSession(sessionId) { session ->
                session.copy(
                    running = true,
                    attachedElementLabel = null,
                    attachedElementSelector = null,
                    pendingImages = emptyList(),
                    updatedAt = now,
                    title = computedTitle,
                )
            }
        }

        val job = scope.launch {
            try {
                if (hadActivePreview) {
                    runCatching { bridge.revertUserscriptPreview() }
                }
                val repairScript = repairScriptId?.let { runCatching { scriptLoader(it) }.getOrNull() }
                val shouldInjectRepair = repairScript != null &&
                    (priorMessages.isEmpty() || lastInjectedRepairId != repairScript.id)

                var draftTestedInTurn = false
                val tools = UserscriptAgentTools(
                    bridge = bridge,
                    visionEnabled = visionEnabled,
                    imageStore = imageStore,
                    sessionKey = imageSessionKey(sessionId),
                    repairingScript = repairScript,
                    onTrialRan = { trialRan.set(true) },
                    onDraftTested = { draft, _, _ ->
                        draftTestedInTurn = true
                        updateIfSessionMatches(tabId, sessionId) { session ->
                            session.copy(
                                draft = draft,
                                editableCode = draft.sourceCode,
                                updatedAt = System.currentTimeMillis(),
                            )
                        }
                    },
                )

                val (contextHeader, currentUrl) = tools.buildUserContextHeader(
                    previousUrl = previousUrl,
                    attachedSelector = attachedSelector,
                    injectRepairScript = if (shouldInjectRepair) repairScript else null,
                )
                val userMessage = AgentMessage.User(
                    id = "usr-${UUID.randomUUID()}",
                    text = text,
                    contextHeader = contextHeader,
                    pickedElementLabel = attachedLabel,
                    images = pendingImages,
                )
                val seedMessages = priorMessages + userMessage
                updateIfSessionMatches(tabId, sessionId) { session ->
                    session.copy(
                        messages = seedMessages,
                        lastPageUrl = currentUrl.ifBlank { session.lastPageUrl },
                        lastInjectedRepairScriptId = if (shouldInjectRepair) repairScript.id else session.lastInjectedRepairScriptId,
                        running = true,
                        updatedAt = System.currentTimeMillis(),
                        title = session.title.ifBlank { computedTitle },
                    )
                }

                var latestMessages = seedMessages
                loop.runTurn(
                    profile = profile,
                    sessionId = sessionId,
                    initialMessages = seedMessages,
                    toolExecutor = tools,
                    approvalModeProvider = { JsApprovalMode.AutoAllowSession },
                    onRequestJsApproval = { JsApprovalDecision.AllowSession },
                    onMessagesUpdated = { updated ->
                        latestMessages = updated
                        updateIfSessionMatches(tabId, sessionId) { session ->
                            session.copy(messages = updated, updatedAt = System.currentTimeMillis())
                        }
                    },
                    onUsageAdded = { delta ->
                        updateIfSessionMatches(tabId, sessionId) { session ->
                            session.copy(totalUsage = session.totalUsage + delta)
                        }
                    },
                    systemPrompt = UserscriptAgentPrompts.systemPrompt(visionEnabled, repairScript),
                    requestOptions = AiRequestOptions(allowVision = visionEnabled),
                )

                if (!draftTestedInTurn) {
                    val lastAssistantText = latestMessages
                        .filterIsInstance<AgentMessage.Assistant>()
                        .lastOrNull()
                        ?.text
                        .orEmpty()
                    val fallbackSource = UserscriptCodeExtractor.extractSource(lastAssistantText)
                    if (fallbackSource != null) {
                        val finalSource = if (repairScript != null) {
                            UserscriptCodeExtractor.ensureRepairIdentity(fallbackSource, repairScript.metadata)
                        } else {
                            fallbackSource
                        }
                        val meta = UserscriptCodeExtractor.validate(finalSource).getOrNull()
                        if (meta != null) {
                            val draft = UserscriptDraftState(
                                sourceCode = finalSource,
                                metadata = meta,
                                summary = UserscriptCodeExtractor.extractSummary(lastAssistantText),
                                replacingScriptId = repairScript?.id,
                                verified = false,
                                verifyReport = null,
                            )
                            updateIfSessionMatches(tabId, sessionId) { session ->
                                session.copy(
                                    draft = draft,
                                    editableCode = finalSource,
                                    updatedAt = System.currentTimeMillis(),
                                )
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                if (trialRan.get()) {
                    runCatching { bridge.revertUserscriptPreview() }
                }
                finalizeStopped(tabId, sessionId)
                activeJobs.remove(sessionId)
            }
        }
        activeJobs[sessionId] = job
    }

    fun cancelRun(tabId: String) {
        val state = _tabStates.value[tabId] ?: return
        val sessionId = state.activeSessionId
        activeJobs.remove(sessionId)?.cancel()
        finalizeStopped(tabId, sessionId)
    }

    fun selectRepairScript(tabId: String, scriptId: String?, scriptName: String? = null) {
        val tabState = ensureTabState(tabId)
        val sessionId = tabState.activeSessionId
        updateIfSessionMatches(tabId, sessionId) { session ->
            val changed = session.targetRepairScriptId != scriptId
            session.copy(
                targetRepairScriptId = scriptId,
                targetRepairScriptName = if (scriptId == null) null else scriptName ?: session.targetRepairScriptName,
                lastInjectedRepairScriptId = if (changed) null else session.lastInjectedRepairScriptId,
            )
        }
        if (scriptId != null && scriptName == null) {
            scope.launch {
                val loaded = runCatching { scriptLoader(scriptId) }.getOrNull() ?: return@launch
                updateIfSessionMatches(tabId, sessionId) { session ->
                    if (session.targetRepairScriptId == scriptId) {
                        session.copy(targetRepairScriptName = loaded.metadata.displayName())
                    } else {
                        session
                    }
                }
            }
        }
    }

    fun openForRepair(tabId: String, scriptId: String) {
        val tabState = ensureTabState(tabId)
        val active = tabState.activeSession
        if (active.targetRepairScriptId == scriptId) return
        if (active.messages.isNotEmpty() || active.draft != null) {
            startNewSession(tabId)
        }
        selectRepairScript(tabId, scriptId)
    }

    fun updateEditableCode(tabId: String, code: String) {
        val tabState = _tabStates.value[tabId] ?: return
        val sessionId = tabState.activeSessionId
        val shouldRevert = tabState.previewActive && tabState.previewSessionId == sessionId
        updateTab(tabId) { current ->
            current.copy(
                previewActive = if (shouldRevert) false else current.previewActive,
                previewSessionId = if (shouldRevert) null else current.previewSessionId,
                previewScriptName = if (shouldRevert) null else current.previewScriptName,
                previewError = null,
            ).updateSession(sessionId) { session ->
                val reparsed = UserscriptMetadataParser.parse(code)
                val updatedDraft = session.draft?.let { d ->
                    d.copy(
                        sourceCode = code,
                        metadata = reparsed ?: d.metadata,
                        verified = false,
                        verifyReport = null,
                        installedVersionLabel = null,
                    )
                }
                session.copy(editableCode = code, draft = updatedDraft)
            }
        }
        if (shouldRevert) {
            val bridge = bridgeFactory(tabId)
            scope.launch { runCatching { bridge.revertUserscriptPreview() } }
        }
    }

    fun startUserPreview(tabId: String, onSuccess: () -> Unit = {}) {
        val tabState = _tabStates.value[tabId] ?: return
        val session = tabState.activeSession
        val code = session.editableCode
        val metadata = UserscriptCodeExtractor.validate(code).getOrElse { err ->
            updateTab(tabId) { it.copy(previewError = err.message ?: "Invalid userscript") }
            return
        }
        val bridge = bridgeFactory(tabId)
        updateTab(tabId) { it.copy(previewError = null) }
        scope.launch {
            val rawReport = try {
                bridge.runUserscriptPreview(metadata, code, verifyJs = null, timeoutMs = PREVIEW_TIMEOUT_MS)
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                JSONObject().put("ok", false).put("error", err.message ?: "Preview failed").toString()
            }
            val parsed = runCatching { JSONObject(rawReport) }.getOrNull()
            val ok = parsed?.optBoolean("ok", false) == true
            if (ok) {
                updateTab(tabId) { current ->
                    current.copy(
                        previewActive = true,
                        previewSessionId = session.sessionId,
                        previewScriptName = metadata.displayName(),
                        previewError = null,
                    )
                }
                withContext(mainDispatcher) { onSuccess() }
            } else {
                val errText = parsed?.optString("error")
                    ?.takeIf { it.isNotBlank() && it != "null" && it != "undefined" }
                    ?: "Preview failed"
                updateTab(tabId) { current ->
                    current.copy(
                        previewActive = false,
                        previewSessionId = null,
                        previewScriptName = null,
                        previewError = errText,
                    )
                }
            }
        }
    }

    fun revertUserPreview(tabId: String) {
        val bridge = bridgeFactory(tabId)
        updateTab(tabId) { current ->
            current.copy(
                previewActive = false,
                previewSessionId = null,
                previewScriptName = null,
                previewError = null,
            )
        }
        scope.launch { runCatching { bridge.revertUserscriptPreview() } }
    }

    fun installDraft(tabId: String) {
        val tabState = _tabStates.value[tabId] ?: return
        val session = tabState.activeSession
        val code = session.editableCode
        val metadata = UserscriptCodeExtractor.validate(code).getOrElse { err ->
            updateTab(tabId) { it.copy(previewError = err.message ?: "Invalid userscript") }
            return
        }
        val replacingId = session.draft?.replacingScriptId ?: session.targetRepairScriptId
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
                updateTab(tabId) { current ->
                    // Clear previewActive without reverting DOM so the confirmed effect stays visible with no flicker.
                    current.copy(
                        previewActive = false,
                        previewSessionId = null,
                        previewScriptName = null,
                        previewError = null,
                    ).updateSession(session.sessionId) { s ->
                        s.copy(
                            draft = (s.draft ?: UserscriptDraftState(code, installed.metadata)).copy(
                                sourceCode = code,
                                metadata = installed.metadata,
                                replacingScriptId = installed.id,
                                installedVersionLabel = "${installed.metadata.name} v${installed.metadata.version}",
                            ),
                        )
                    }
                }
            }.onFailure { err ->
                updateTab(tabId) {
                    it.copy(previewError = err.message ?: err::class.simpleName ?: "Install failed")
                }
            }
        }
    }

    fun clearDraft(tabId: String) {
        val tabState = _tabStates.value[tabId] ?: return
        val sessionId = tabState.activeSessionId
        val shouldRevert = tabState.previewActive && tabState.previewSessionId == sessionId
        updateTab(tabId) { current ->
            current.copy(
                previewActive = if (shouldRevert) false else current.previewActive,
                previewSessionId = if (shouldRevert) null else current.previewSessionId,
                previewScriptName = if (shouldRevert) null else current.previewScriptName,
                previewError = null,
            ).updateSession(sessionId) { it.copy(draft = null, editableCode = "") }
        }
        if (shouldRevert) {
            val bridge = bridgeFactory(tabId)
            scope.launch { runCatching { bridge.revertUserscriptPreview() } }
        }
    }

    fun attachPickedElement(tabId: String, label: String, selector: String) {
        if (selector.isBlank()) return
        val tabState = ensureTabState(tabId)
        updateIfSessionMatches(tabId, tabState.activeSessionId) {
            it.copy(attachedElementLabel = label.ifBlank { selector }, attachedElementSelector = selector)
        }
    }

    fun clearAttachedElement(tabId: String) {
        val session = _tabStates.value[tabId]?.activeSession ?: return
        updateIfSessionMatches(tabId, session.sessionId) {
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
                updateIfSessionMatches(tabId, sessionId) {
                    it.copy(pendingImages = (it.pendingImages + saved).takeLast(MAX_PENDING_IMAGES))
                }
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        }
    }

    fun removePendingImage(tabId: String, imageId: String) {
        val session = _tabStates.value[tabId]?.activeSession ?: return
        val removed = session.pendingImages.firstOrNull { it.id == imageId } ?: return
        updateIfSessionMatches(tabId, session.sessionId) {
            it.copy(pendingImages = it.pendingImages.filterNot { img -> img.id == imageId })
        }
        scope.launch { imageStore.deleteImage(removed) }
    }

    fun startNewSession(tabId: String) {
        val current = _tabStates.value[tabId] ?: return
        val active = current.activeSession
        if (active.messages.isEmpty() && !active.running && active.pendingImages.isEmpty() && active.draft == null) {
            return
        }
        if (active.running || activeJobs[active.sessionId]?.isActive == true) {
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
        activeJobs.remove(sessionId)?.cancel()
        val hadPreview = _tabStates.value[tabId]?.let { it.previewActive && it.previewSessionId == sessionId } == true
        val fallbackId = newSessionId()
        val now = System.currentTimeMillis()
        _tabStates.update { map ->
            val state = map[tabId] ?: return@update map
            val updated = state.deleteSession(sessionId, fallbackId, now)
            if (updated == null) map - tabId else map + (tabId to updated)
        }
        imageStore.clearSession(imageSessionKey(sessionId))
        if (hadPreview) {
            val bridge = bridgeFactory(tabId)
            scope.launch { runCatching { bridge.revertUserscriptPreview() } }
        }
    }

    fun onTabPageStarted(tabId: String, @Suppress("UNUSED_PARAMETER") url: String) {
        updateTab(tabId) { current ->
            if (!current.previewActive && current.previewError == null) current
            else current.copy(
                previewActive = false,
                previewSessionId = null,
                previewScriptName = null,
                previewError = null,
            )
        }
    }

    fun removeTabs(tabIds: Set<String>) {
        if (tabIds.isEmpty()) return
        val current = _tabStates.value
        val imageKeysToClear = mutableListOf<String>()
        for (id in tabIds) {
            val state = current[id] ?: continue
            for (session in state.sessions) {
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
            activeJobs.remove(id)?.cancel()
        }
    }

    private fun ensureTabState(tabId: String): TabUserscriptAiState {
        var resolved: TabUserscriptAiState? = null
        val freshId = newSessionId()
        val now = System.currentTimeMillis()
        _tabStates.update { map ->
            val existing = map[tabId]
            if (existing != null) {
                resolved = existing
                map
            } else {
                val created = TabUserscriptAiState.initial(tabId, freshId, now)
                resolved = created
                map + (tabId to created)
            }
        }
        return requireNotNull(resolved)
    }

    private fun updateTab(tabId: String, transform: (TabUserscriptAiState) -> TabUserscriptAiState) {
        _tabStates.update { map ->
            val state = map[tabId] ?: return@update map
            val updated = transform(state)
            if (updated === state) map else map + (tabId to updated)
        }
    }

    private fun updateIfSessionMatches(
        tabId: String,
        sessionId: String,
        transform: (UserscriptChatSessionState) -> UserscriptChatSessionState,
    ) {
        updateTab(tabId) { it.updateSession(sessionId, transform) }
    }

    private fun finalizeStopped(tabId: String, sessionId: String) {
        updateTab(tabId) { it.finalizeSessionStopped(sessionId) }
    }

    private fun imageSessionKey(sessionId: String): String = "us_$sessionId"

    private fun newSessionId(): String = UUID.randomUUID().toString().replace("-", "")

    companion object {
        const val MAX_STEPS: Int = 12
        const val PREVIEW_TIMEOUT_MS: Long = 8_000L
        private const val MAX_PENDING_IMAGES = 6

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
    }
}
