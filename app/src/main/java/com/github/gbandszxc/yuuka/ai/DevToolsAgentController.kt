package com.github.gbandszxc.yuuka.ai

import android.graphics.Bitmap
import com.github.gbandszxc.yuuka.data.repository.AiConfigStore
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

class DevToolsAgentController(
    scope: CoroutineScope,
    aiConfigs: AiConfigStore,
    llmClient: AiStreamTransport,
    bridgeFactory: (tabId: String) -> WebPageBridge,
    private val imageStore: SessionImageStore,
) {
    private val pendingApprovals = ConcurrentHashMap<String, CompletableDeferred<JsApprovalDecision>>()

    private val engine = AgentSessionEngine<DevToolsSessionExtra, Unit>(
        namespace = "dt",
        scope = scope,
        profileProvider = { aiConfigs.states.value.activeProfile },
        llmClient = llmClient,
        imageStore = imageStore,
        bridgeFactory = bridgeFactory,
        initialSessionExtra = { DevToolsSessionExtra() },
        initialTabExtra = { Unit },
        onStopSessionExtra = { it.copy(pendingApproval = null) },
        onSessionCancelled = { sessionId -> pendingApprovals.remove(sessionId)?.cancel() },
    )

    val tabStates: StateFlow<Map<String, DevToolsTabAiState>> = engine.tabStates

    fun sendMessage(tabId: String, rawText: String) {
        engine.sendMessage(
            tabId = tabId,
            rawText = rawText,
            prepareTurn = { input ->
                val tools = DevToolsAgentTools(
                    bridge = input.bridge,
                    visionEnabled = input.visionEnabled,
                    imageStore = imageStore,
                    sessionKey = input.imageSessionKey,
                )
                val (contextHeader, currentUrl) = tools.buildUserContextHeader(
                    previousUrl = input.previousUrl,
                    attachedSelector = input.attachedSelector,
                )
                AgentTurnPlan(
                    systemPrompt = DevToolsAgentPrompts.systemPrompt(input.visionEnabled),
                    toolExecutor = tools,
                    contextHeader = contextHeader,
                    currentUrl = currentUrl,
                    requestOptions = AiRequestOptions(allowVision = input.visionEnabled),
                    approvalGate = ToolApprovalGate { call, _ ->
                        val args = parseArgumentsObject(call.argumentsJson)
                        val decision = requestApproval(
                            tabId = input.tabId,
                            sessionId = input.sessionId,
                            pending = PendingJsApproval(
                                toolCallId = call.id,
                                code = args.optNonNullString("code"),
                                reason = args.optNonNullString("reason"),
                            ),
                        )
                        if (decision == JsApprovalDecision.Deny) {
                            ToolApprovalResult.Deny(DENIED_JS_OUTPUT)
                        } else {
                            ToolApprovalResult.Allow
                        }
                    },
                )
            },
        )
    }

    private suspend fun requestApproval(
        tabId: String,
        sessionId: String,
        pending: PendingJsApproval,
    ): JsApprovalDecision {
        val current = engine.findSession(tabId, sessionId) ?: return JsApprovalDecision.Deny
        if (current.approvalMode == JsApprovalMode.AutoAllowSession) {
            return JsApprovalDecision.AllowSession
        }
        val deferred = CompletableDeferred<JsApprovalDecision>()
        pendingApprovals.put(sessionId, deferred)?.cancel()
        engine.updateSession(tabId, sessionId) {
            it.copy(extra = it.extra.copy(pendingApproval = pending))
        }
        return try {
            val decision = deferred.await()
            engine.updateSession(tabId, sessionId) {
                it.copy(
                    extra = it.extra.copy(
                        approvalMode = if (decision == JsApprovalDecision.AllowSession) {
                            JsApprovalMode.AutoAllowSession
                        } else {
                            it.extra.approvalMode
                        },
                        pendingApproval = null,
                    ),
                )
            }
            decision
        } finally {
            pendingApprovals.remove(sessionId, deferred)
        }
    }

    fun cancelRun(tabId: String) = engine.cancelRun(tabId)

    fun respondToApproval(tabId: String, toolCallId: String, decision: JsApprovalDecision) {
        val active = tabStates.value[tabId]?.activeSession ?: return
        if (active.pendingApproval?.toolCallId != toolCallId) return
        pendingApprovals[active.sessionId]?.complete(decision)
    }

    fun setApprovalMode(tabId: String, mode: JsApprovalMode) {
        val tabState = engine.ensureTabState(tabId)
        val active = tabState.activeSession
        engine.updateSession(tabId, active.sessionId) {
            it.copy(extra = it.extra.copy(approvalMode = mode))
        }
        if (mode == JsApprovalMode.AutoAllowSession && active.pendingApproval != null) {
            pendingApprovals[active.sessionId]?.complete(JsApprovalDecision.AllowSession)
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

    fun removeTabs(tabIds: Set<String>) = engine.removeTabs(tabIds)

    fun clearAll() = engine.clearAll()

    private companion object {
        const val DENIED_JS_OUTPUT =
            "User denied JavaScript execution. Continue diagnosing with read-only tools or ask the user."
    }
}
