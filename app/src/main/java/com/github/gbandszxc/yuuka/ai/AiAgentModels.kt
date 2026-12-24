package com.github.gbandszxc.yuuka.ai

import java.io.BufferedReader
import org.json.JSONObject

data class ToolSpec(
    val name: String,
    val description: String,
    val parametersSchema: JSONObject,
    val requiresApproval: Boolean = false,
)

data class ToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String,
)

enum class AgentImageSource {
    UserUpload,
    PageImage,
    PageScreenshot,
}

data class AgentImageAttachment(
    val id: String,
    val filePath: String,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val byteSize: Long,
    val source: AgentImageSource,
    val label: String = "",
    val sourceUrl: String = "",
)

data class ToolExecutionResult(
    val output: String,
    val isError: Boolean = false,
    val durationMs: Long = 0L,
    val images: List<AgentImageAttachment> = emptyList(),
)

interface AgentToolExecutor {
    val specs: List<ToolSpec>
    suspend fun execute(call: ToolCall): ToolExecutionResult
}

data class AiUsage(
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val cacheReadTokens: Int = 0,
    val cacheWriteTokens: Int = 0,
) {
    operator fun plus(other: AiUsage): AiUsage = AiUsage(
        inputTokens = inputTokens + other.inputTokens,
        outputTokens = outputTokens + other.outputTokens,
        cacheReadTokens = cacheReadTokens + other.cacheReadTokens,
        cacheWriteTokens = cacheWriteTokens + other.cacheWriteTokens,
    )
}

sealed interface StreamEvent {
    data class TextDelta(val text: String) : StreamEvent
    data class ReasoningDelta(val text: String) : StreamEvent
    data class ThinkingSignatureDelta(val signature: String) : StreamEvent
    data class ToolCallDelta(val call: ToolCall) : StreamEvent
    data class Usage(val usage: AiUsage) : StreamEvent
    data class Finished(val reason: String?) : StreamEvent
}

sealed interface AgentMessage {
    data class User(
        val id: String,
        val text: String,
        val contextHeader: String = "",
        val pickedElementLabel: String? = null,
        val images: List<AgentImageAttachment> = emptyList(),
    ) : AgentMessage

    data class Assistant(
        val id: String,
        val text: String = "",
        val reasoning: String = "",
        val thinkingSignature: String = "",
        val toolCalls: List<ToolCall> = emptyList(),
        val usage: AiUsage? = null,
        val isStreaming: Boolean = false,
        val error: String? = null,
    ) : AgentMessage

    data class Tool(
        val id: String,
        val toolCallId: String,
        val toolName: String,
        val argumentsSummary: String,
        val output: String,
        val isError: Boolean = false,
        val durationMs: Long = 0L,
        val images: List<AgentImageAttachment> = emptyList(),
    ) : AgentMessage
}

enum class JsApprovalMode {
    Ask,
    AutoAllowSession,
}

enum class JsApprovalDecision {
    AllowOnce,
    AllowSession,
    Deny,
}

data class PendingJsApproval(
    val toolCallId: String,
    val code: String,
    val reason: String,
)

data class DevToolsChatSessionState(
    val tabId: String,
    val sessionId: String,
    val messages: List<AgentMessage> = emptyList(),
    val running: Boolean = false,
    val approvalMode: JsApprovalMode = JsApprovalMode.Ask,
    val pendingApproval: PendingJsApproval? = null,
    val attachedElementLabel: String? = null,
    val attachedElementSelector: String? = null,
    val pendingImages: List<AgentImageAttachment> = emptyList(),
    val totalUsage: AiUsage = AiUsage(),
    val lastPageUrl: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    val title: String = "",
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

data class DevToolsTabAiState(
    val tabId: String,
    val activeSessionId: String,
    val sessions: List<DevToolsChatSessionState>,
) {
    val activeSession: DevToolsChatSessionState
        get() = sessions.firstOrNull { it.sessionId == activeSessionId } ?: sessions.last()

    val historySessions: List<DevToolsChatSessionState>
        get() = sessions.filter { it.messages.isNotEmpty() }.sortedByDescending { it.updatedAt }

    val hasOtherSavedSessions: Boolean
        get() = historySessions.any { it.sessionId != activeSession.sessionId }

    fun finalizeSessionStopped(sessionId: String): DevToolsTabAiState =
        updateSession(sessionId) { session ->
            val settledMessages = session.messages.map { msg ->
                if (msg is AgentMessage.Assistant && msg.isStreaming) msg.copy(isStreaming = false) else msg
            }
            session.copy(running = false, pendingApproval = null, messages = settledMessages)
        }

    fun evictedSessionIdsForNewSession(): List<String> {
        val current = activeSession
        if (current.messages.isEmpty() && !current.running && current.pendingImages.isEmpty()) return emptyList()
        val kept = sessions.filter { it.sessionId == current.sessionId || it.messages.isNotEmpty() }
        if (kept.size < MAX_SESSIONS_PER_TAB) return emptyList()
        val evictCount = kept.size - MAX_SESSIONS_PER_TAB + 1
        return kept.sortedBy { it.updatedAt }.take(evictCount).map { it.sessionId }
    }

    fun startNewSession(newSessionId: String, now: Long): DevToolsTabAiState {
        val current = activeSession
        if (current.messages.isEmpty() && !current.running && current.pendingImages.isEmpty()) return this
        val stopped = finalizeSessionStopped(current.sessionId)
        val kept = stopped.sessions.filter { it.sessionId == current.sessionId || it.messages.isNotEmpty() }
        val trimmed = if (kept.size >= MAX_SESSIONS_PER_TAB) {
            val evictCount = kept.size - MAX_SESSIONS_PER_TAB + 1
            val toEvict = kept
                .sortedBy { it.updatedAt }
                .take(evictCount)
                .mapTo(HashSet()) { it.sessionId }
            kept.filterNot { it.sessionId in toEvict }
        } else {
            kept
        }
        val fresh = DevToolsChatSessionState(
            tabId = tabId,
            sessionId = newSessionId,
            approvalMode = JsApprovalMode.Ask,
            createdAt = now,
            updatedAt = now,
        )
        return copy(activeSessionId = newSessionId, sessions = trimmed + fresh)
    }

    fun selectSession(targetSessionId: String): DevToolsTabAiState {
        if (sessions.none { it.sessionId == targetSessionId }) return this
        val kept = sessions.filter { it.sessionId == targetSessionId || it.messages.isNotEmpty() || it.running }
        return copy(activeSessionId = targetSessionId, sessions = kept)
    }

    fun deleteSession(targetSessionId: String, fallbackSessionId: String, now: Long): DevToolsTabAiState? {
        val remaining = sessions.filterNot { it.sessionId == targetSessionId }
        if (remaining.isEmpty()) return null
        if (activeSessionId != targetSessionId) {
            return copy(sessions = remaining)
        }
        val nextActive = remaining.maxByOrNull { it.updatedAt }
            ?: DevToolsChatSessionState(
                tabId = tabId,
                sessionId = fallbackSessionId,
                createdAt = now,
                updatedAt = now,
            )
        return copy(activeSessionId = nextActive.sessionId, sessions = remaining)
    }

    fun updateSession(
        sessionId: String,
        transform: (DevToolsChatSessionState) -> DevToolsChatSessionState,
    ): DevToolsTabAiState {
        val index = sessions.indexOfFirst { it.sessionId == sessionId }
        if (index < 0) return this
        val updated = transform(sessions[index])
        if (updated === sessions[index]) return this
        val next = sessions.toMutableList()
        next[index] = updated
        return copy(sessions = next)
    }

    companion object {
        const val MAX_SESSIONS_PER_TAB = 20

        fun initial(tabId: String, sessionId: String, now: Long = System.currentTimeMillis()): DevToolsTabAiState {
            val session = DevToolsChatSessionState(
                tabId = tabId,
                sessionId = sessionId,
                createdAt = now,
                updatedAt = now,
            )
            return DevToolsTabAiState(
                tabId = tabId,
                activeSessionId = sessionId,
                sessions = listOf(session),
            )
        }
    }
}

class AiHttpException(val statusCode: Int, message: String) : Exception(message)

fun AgentMessage.User.wireText(): String =
    if (contextHeader.isBlank()) text else "$contextHeader\n\n$text"

internal interface ProtocolStreamParser {
    fun feed(eventName: String, data: String, emit: (StreamEvent) -> Unit): Boolean
    fun finish(emit: (StreamEvent) -> Unit)
}

internal fun JSONObject.optNonNullString(key: String): String =
    if (isNull(key)) "" else optString(key, "")

internal fun parseArgumentsObject(raw: String): JSONObject {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return JSONObject()
    return runCatching { JSONObject(trimmed) }.getOrElse { JSONObject() }
}

internal fun extractJsonErrorMessage(root: JSONObject): String {
    val errorNode = if (root.isNull("error")) null else root.opt("error")
    val message = when (errorNode) {
        is JSONObject -> errorNode.optNonNullString("message")
            .ifBlank { errorNode.optNonNullString("type") }
        is String -> errorNode
        else -> ""
    }
    return message
        .ifBlank { root.optNonNullString("message") }
        .ifBlank { root.optNonNullString("detail") }
        .ifBlank { "Upstream stream error" }
}

internal fun forEachSseEvent(
    reader: BufferedReader,
    onEvent: (eventName: String, data: String) -> Boolean,
) {
    var currentEvent = ""
    val dataLines = mutableListOf<String>()

    fun dispatch(): Boolean {
        if (dataLines.isEmpty()) {
            currentEvent = ""
            return true
        }
        val payload = dataLines.joinToString("\n")
        val eventName = currentEvent
        currentEvent = ""
        dataLines.clear()
        return onEvent(eventName, payload)
    }

    while (true) {
        val rawLine = reader.readLine() ?: break
        val line = rawLine.trimEnd('\r')
        when {
            line.isEmpty() -> if (!dispatch()) return
            line.startsWith(":") -> continue
            line.startsWith("event:") -> {
                currentEvent = line.substring(6).removePrefix(" ").trim()
            }
            line.startsWith("data:") -> {
                dataLines.add(line.substring(5).removePrefix(" "))
            }
        }
    }
    dispatch()
}
