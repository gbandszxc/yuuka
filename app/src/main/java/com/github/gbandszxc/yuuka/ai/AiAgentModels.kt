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

data class DevToolsSessionExtra(
    val approvalMode: JsApprovalMode = JsApprovalMode.Ask,
    val pendingApproval: PendingJsApproval? = null,
)

typealias DevToolsChatSessionState = AgentSessionState<DevToolsSessionExtra>
typealias DevToolsTabAiState = AgentTabState<DevToolsSessionExtra, Unit>

val DevToolsChatSessionState.approvalMode: JsApprovalMode
    get() = extra.approvalMode

val DevToolsChatSessionState.pendingApproval: PendingJsApproval?
    get() = extra.pendingApproval

val DevToolsTabAiState.historySessions: List<DevToolsChatSessionState>
    get() = savedHistory()

val DevToolsTabAiState.hasOtherSavedSessions: Boolean
    get() = hasOtherHistory()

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
