package com.github.gbandszxc.yuuka.ai.userscript

import android.graphics.Bitmap
import com.github.gbandszxc.yuuka.ai.AgentMessage
import com.github.gbandszxc.yuuka.ai.AgentSessionEngine
import com.github.gbandszxc.yuuka.ai.AgentTurnPlan
import com.github.gbandszxc.yuuka.ai.AiModelRole
import com.github.gbandszxc.yuuka.ai.AiProviderProfile
import com.github.gbandszxc.yuuka.ai.AiRequestOptions
import com.github.gbandszxc.yuuka.ai.AiStreamTransport
import com.github.gbandszxc.yuuka.ai.SessionImageStore
import com.github.gbandszxc.yuuka.ai.WebPageBridge
import com.github.gbandszxc.yuuka.data.repository.AiConfigStore
import com.github.gbandszxc.yuuka.data.repository.YuukaRepository
import com.github.gbandszxc.yuuka.toInstalledUserscript
import com.github.gbandszxc.yuuka.userscript.InstalledUserscript
import com.github.gbandszxc.yuuka.userscript.UserscriptInstaller
import com.github.gbandszxc.yuuka.userscript.UserscriptMetadataParser
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class AiUserscriptAgent internal constructor(
    private val scope: CoroutineScope,
    profileProvider: () -> AiProviderProfile?,
    llmClient: AiStreamTransport,
    private val imageStore: SessionImageStore,
    private val bridgeFactory: (tabId: String) -> WebPageBridge,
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
        bridgeFactory: (tabId: String) -> WebPageBridge,
        repository: YuukaRepository,
        userscriptInstaller: UserscriptInstaller,
        onInstalledRefresh: () -> Unit = {},
    ) : this(
        scope = scope,
        profileProvider = {
            val state = aiConfigs.states.value
            state.profileFor(AiModelRole.Smart) ?: state.profileFor(AiModelRole.Default)
        },
        llmClient = llmClient,
        imageStore = imageStore,
        bridgeFactory = bridgeFactory,
        scriptLoader = { scriptId -> repository.getUserscript(scriptId)?.toInstalledUserscript() },
        installer = { sourceCode, replacing ->
            userscriptInstaller.installFromSource(sourceCode = sourceCode, downloadUrl = null, replacing = replacing)
        },
        onInstalledRefresh = onInstalledRefresh,
    )

    private val engine = AgentSessionEngine<UserscriptSessionExtra, UserscriptTabExtra>(
        namespace = "us",
        scope = scope,
        profileProvider = profileProvider,
        llmClient = llmClient,
        imageStore = imageStore,
        bridgeFactory = bridgeFactory,
        initialSessionExtra = { UserscriptSessionExtra() },
        initialTabExtra = { UserscriptTabExtra() },
        sessionHasContent = { it.draft != null },
        onTabExtraAfterSessionDelete = { tabExtra, deletedSessionId ->
            if (tabExtra.previewSessionId == deletedSessionId) UserscriptTabExtra() else tabExtra
        },
        onSessionDeleted = { tabId, sessionId, previousTab ->
            if (previousTab.previewActive && previousTab.previewSessionId == sessionId) {
                val bridge = bridgeFactory(tabId)
                scope.launch { runCatching { bridge.revertUserscriptPreview() } }
            }
        },
        maxSteps = MAX_STEPS,
    )

    val tabStates: StateFlow<Map<String, TabUserscriptAiState>> = engine.tabStates

    fun sendMessage(tabId: String, rawText: String) {
        engine.sendMessage(
            tabId = tabId,
            rawText = rawText,
            fallbackTitle = { it.targetRepairScriptName.orEmpty() },
            beforeLaunch = { current, _ ->
                if (current.previewActive) {
                    current.copy(tabExtra = UserscriptTabExtra())
                } else {
                    current.copy(tabExtra = current.tabExtra.copy(previewError = null))
                }
            },
            prepareTurn = { input ->
                val hadActivePreview = input.tabExtra.previewActive
                if (hadActivePreview) {
                    runCatching { input.bridge.revertUserscriptPreview() }
                }
                val repairScriptId = input.sessionExtra.targetRepairScriptId
                val repairScript = repairScriptId?.let { runCatching { scriptLoader(it) }.getOrNull() }
                val shouldInjectRepair = repairScript != null &&
                    (input.priorMessages.isEmpty() || input.sessionExtra.lastInjectedRepairScriptId != repairScript.id)

                val trialRan = AtomicBoolean(false)
                var draftTestedInTurn = false
                val tools = UserscriptAgentTools(
                    bridge = input.bridge,
                    visionEnabled = input.visionEnabled,
                    imageStore = imageStore,
                    sessionKey = input.imageSessionKey,
                    repairingScript = repairScript,
                    onTrialRan = { trialRan.set(true) },
                    onDraftTested = { draft, _, _ ->
                        draftTestedInTurn = true
                        engine.updateSession(input.tabId, input.sessionId) { session ->
                            session.copy(
                                updatedAt = System.currentTimeMillis(),
                                extra = session.extra.copy(
                                    draft = draft,
                                    editableCode = draft.sourceCode,
                                ),
                            )
                        }
                    },
                )
                val (contextHeader, currentUrl) = tools.buildUserContextHeader(
                    previousUrl = input.previousUrl,
                    attachedSelector = input.attachedSelector,
                    injectRepairScript = if (shouldInjectRepair) repairScript else null,
                )

                AgentTurnPlan(
                    systemPrompt = UserscriptAgentPrompts.systemPrompt(input.visionEnabled, repairScript),
                    toolExecutor = tools,
                    contextHeader = contextHeader,
                    currentUrl = currentUrl,
                    requestOptions = AiRequestOptions(allowVision = input.visionEnabled),
                    onSeedSession = { session ->
                        if (shouldInjectRepair) {
                            session.copy(extra = session.extra.copy(lastInjectedRepairScriptId = repairScript.id))
                        } else {
                            session
                        }
                    },
                    onTurnCompleted = { finalMessages ->
                        if (!draftTestedInTurn) {
                            extractFallbackDraft(
                                tabId = input.tabId,
                                sessionId = input.sessionId,
                                finalMessages = finalMessages,
                                repairScript = repairScript,
                            )
                        }
                    },
                    onTurnFinally = {
                        if (trialRan.get()) {
                            runCatching { input.bridge.revertUserscriptPreview() }
                        }
                    },
                )
            },
        )
    }

    private fun extractFallbackDraft(
        tabId: String,
        sessionId: String,
        finalMessages: List<AgentMessage>,
        repairScript: InstalledUserscript?,
    ) {
        val lastAssistantText = finalMessages
            .filterIsInstance<AgentMessage.Assistant>()
            .lastOrNull()
            ?.text
            .orEmpty()
        val fallbackSource = UserscriptCodeExtractor.extractSource(lastAssistantText) ?: return
        val finalSource = if (repairScript != null) {
            UserscriptCodeExtractor.ensureRepairIdentity(fallbackSource, repairScript.metadata)
        } else {
            fallbackSource
        }
        val meta = UserscriptCodeExtractor.validate(finalSource).getOrNull() ?: return
        val draft = UserscriptDraftState(
            sourceCode = finalSource,
            metadata = meta,
            summary = UserscriptCodeExtractor.extractSummary(lastAssistantText),
            replacingScriptId = repairScript?.id,
            verified = false,
            verifyReport = null,
        )
        engine.updateSession(tabId, sessionId) { session ->
            session.copy(
                updatedAt = System.currentTimeMillis(),
                extra = session.extra.copy(draft = draft, editableCode = finalSource),
            )
        }
    }

    fun cancelRun(tabId: String) = engine.cancelRun(tabId)

    fun selectRepairScript(tabId: String, scriptId: String?, scriptName: String? = null) {
        val tabState = engine.ensureTabState(tabId)
        val sessionId = tabState.activeSessionId
        engine.updateSession(tabId, sessionId) { session ->
            val changed = session.targetRepairScriptId != scriptId
            session.copy(
                extra = session.extra.copy(
                    targetRepairScriptId = scriptId,
                    targetRepairScriptName = if (scriptId == null) null else scriptName ?: session.targetRepairScriptName,
                    lastInjectedRepairScriptId = if (changed) null else session.extra.lastInjectedRepairScriptId,
                ),
            )
        }
        if (scriptId != null && scriptName == null) {
            scope.launch {
                val loaded = runCatching { scriptLoader(scriptId) }.getOrNull() ?: return@launch
                engine.updateSession(tabId, sessionId) { session ->
                    if (session.targetRepairScriptId == scriptId) {
                        session.copy(extra = session.extra.copy(targetRepairScriptName = loaded.metadata.displayName()))
                    } else {
                        session
                    }
                }
            }
        }
    }

    fun openForRepair(tabId: String, scriptId: String) {
        val tabState = engine.ensureTabState(tabId)
        val active = tabState.activeSession
        if (active.targetRepairScriptId == scriptId) return
        if (active.messages.isNotEmpty() || active.draft != null) {
            engine.startNewSession(tabId)
        }
        selectRepairScript(tabId, scriptId)
    }

    fun updateEditableCode(tabId: String, code: String) {
        val tabState = engine.currentTabState(tabId) ?: return
        val sessionId = tabState.activeSessionId
        val shouldRevert = tabState.previewActive && tabState.previewSessionId == sessionId
        engine.updateTab(tabId) { current ->
            val nextTabExtra = if (shouldRevert) UserscriptTabExtra() else current.tabExtra.copy(previewError = null)
            current.copy(tabExtra = nextTabExtra).updateSession(sessionId) { session ->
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
                session.copy(extra = session.extra.copy(editableCode = code, draft = updatedDraft))
            }
        }
        if (shouldRevert) {
            val bridge = bridgeFactory(tabId)
            scope.launch { runCatching { bridge.revertUserscriptPreview() } }
        }
    }

    fun startUserPreview(tabId: String, onSuccess: () -> Unit = {}) {
        val tabState = engine.currentTabState(tabId) ?: return
        val session = tabState.activeSession
        val code = session.editableCode
        val metadata = UserscriptCodeExtractor.validate(code).getOrElse { err ->
            engine.updateTab(tabId) {
                it.copy(tabExtra = it.tabExtra.copy(previewError = err.message ?: "Invalid userscript"))
            }
            return
        }
        val bridge = bridgeFactory(tabId)
        engine.updateTab(tabId) { it.copy(tabExtra = it.tabExtra.copy(previewError = null)) }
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
                engine.updateTab(tabId) { current ->
                    current.copy(
                        tabExtra = UserscriptTabExtra(
                            previewActive = true,
                            previewSessionId = session.sessionId,
                            previewScriptName = metadata.displayName(),
                            previewError = null,
                        ),
                    )
                }
                withContext(mainDispatcher) { onSuccess() }
            } else {
                val errText = parsed?.optString("error")
                    ?.takeIf { it.isNotBlank() && it != "null" && it != "undefined" }
                    ?: "Preview failed"
                engine.updateTab(tabId) { current ->
                    current.copy(tabExtra = UserscriptTabExtra(previewError = errText))
                }
            }
        }
    }

    fun revertUserPreview(tabId: String) {
        val bridge = bridgeFactory(tabId)
        engine.updateTab(tabId) { it.copy(tabExtra = UserscriptTabExtra()) }
        scope.launch { runCatching { bridge.revertUserscriptPreview() } }
    }

    fun installDraft(tabId: String) {
        val tabState = engine.currentTabState(tabId) ?: return
        val session = tabState.activeSession
        val code = session.editableCode
        val metadata = UserscriptCodeExtractor.validate(code).getOrElse { err ->
            engine.updateTab(tabId) {
                it.copy(tabExtra = it.tabExtra.copy(previewError = err.message ?: "Invalid userscript"))
            }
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
                engine.updateTab(tabId) { current ->
                    // Clear previewActive without reverting DOM so the confirmed effect stays visible with no flicker.
                    current.copy(tabExtra = UserscriptTabExtra()).updateSession(session.sessionId) { s ->
                        s.copy(
                            extra = s.extra.copy(
                                draft = (s.draft ?: UserscriptDraftState(code, installed.metadata)).copy(
                                    sourceCode = code,
                                    metadata = installed.metadata,
                                    replacingScriptId = installed.id,
                                    installedVersionLabel = "${installed.metadata.name} v${installed.metadata.version}",
                                ),
                            ),
                        )
                    }
                }
            }.onFailure { err ->
                engine.updateTab(tabId) {
                    it.copy(
                        tabExtra = it.tabExtra.copy(
                            previewError = err.message ?: err::class.simpleName ?: "Install failed",
                        ),
                    )
                }
            }
        }
    }

    fun clearDraft(tabId: String) {
        val tabState = engine.currentTabState(tabId) ?: return
        val sessionId = tabState.activeSessionId
        val shouldRevert = tabState.previewActive && tabState.previewSessionId == sessionId
        engine.updateTab(tabId) { current ->
            val nextTabExtra = if (shouldRevert) UserscriptTabExtra() else current.tabExtra.copy(previewError = null)
            current.copy(tabExtra = nextTabExtra).updateSession(sessionId) {
                it.copy(extra = it.extra.copy(draft = null, editableCode = ""))
            }
        }
        if (shouldRevert) {
            val bridge = bridgeFactory(tabId)
            scope.launch { runCatching { bridge.revertUserscriptPreview() } }
        }
    }

    fun attachPickedElement(tabId: String, label: String, selector: String) =
        engine.attachPickedElement(tabId, label, selector)

    fun clearAttachedElement(tabId: String) = engine.clearAttachedElement(tabId)

    fun attachUserImage(tabId: String, bitmap: Bitmap, label: String = "") =
        engine.attachUserImage(tabId, bitmap, label)

    fun attachPageScreenshot(tabId: String) = engine.attachPageScreenshot(tabId)

    fun removePendingImage(tabId: String, imageId: String) =
        engine.removePendingImage(tabId, imageId)

    fun startNewSession(tabId: String) = engine.startNewSession(tabId)

    fun selectSession(tabId: String, sessionId: String) = engine.selectSession(tabId, sessionId)

    fun deleteSession(tabId: String, sessionId: String) = engine.deleteSession(tabId, sessionId)

    fun onTabPageStarted(tabId: String, @Suppress("UNUSED_PARAMETER") url: String) {
        engine.updateTab(tabId) { current ->
            if (!current.previewActive && current.previewError == null) current
            else current.copy(tabExtra = UserscriptTabExtra())
        }
    }

    fun removeTabs(tabIds: Set<String>) = engine.removeTabs(tabIds)

    fun clearAll() = engine.clearAll()

    companion object {
        const val MAX_STEPS: Int = 12
        const val PREVIEW_TIMEOUT_MS: Long = 8_000L
    }
}
