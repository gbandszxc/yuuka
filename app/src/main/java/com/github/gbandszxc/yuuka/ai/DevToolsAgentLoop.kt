package com.github.gbandszxc.yuuka.ai

import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import org.json.JSONObject

class DevToolsAgentLoop(
    private val transport: AiStreamTransport,
    private val maxSteps: Int = 12,
    private val maxToolOutputChars: Int = 12_000,
) {
    suspend fun runTurn(
        profile: AiProviderProfile,
        sessionId: String,
        initialMessages: List<AgentMessage>,
        toolExecutor: AgentToolExecutor,
        approvalModeProvider: () -> JsApprovalMode,
        onRequestJsApproval: suspend (PendingJsApproval) -> JsApprovalDecision,
        onMessagesUpdated: (List<AgentMessage>) -> Unit,
        onUsageAdded: (AiUsage) -> Unit,
        systemPrompt: String = DevToolsAgentPrompts.SYSTEM_PROMPT,
        requestOptions: AiRequestOptions = AiRequestOptions(),
    ) {
        val working = initialMessages.toMutableList()
        val specsByName = toolExecutor.specs.associateBy { it.name }

        for (step in 0 until maxSteps) {
            coroutineContext.ensureActive()

            val assistantId = nextId("asst")
            val assistantIndex = working.size
            working.add(AgentMessage.Assistant(id = assistantId, isStreaming = true))
            onMessagesUpdated(working.toList())

            val textBuf = StringBuilder()
            val reasoningBuf = StringBuilder()
            val sigBuf = StringBuilder()
            val toolCalls = mutableListOf<ToolCall>()
            var stepUsage: AiUsage? = null
            var lastEmitMs = 0L

            fun emitSnapshot(isStreaming: Boolean, error: String? = null, force: Boolean = false) {
                working[assistantIndex] = AgentMessage.Assistant(
                    id = assistantId,
                    text = textBuf.toString(),
                    reasoning = reasoningBuf.toString(),
                    thinkingSignature = sigBuf.toString(),
                    toolCalls = toolCalls.toList(),
                    usage = stepUsage,
                    isStreaming = isStreaming,
                    error = error,
                )
                val nowMs = System.nanoTime() / 1_000_000L
                if (force || nowMs - lastEmitMs >= STREAM_THROTTLE_MS) {
                    lastEmitMs = nowMs
                    onMessagesUpdated(working.toList())
                }
            }

            try {
                val requestHistory = working.subList(0, assistantIndex).toList()
                transport.stream(
                    profile = profile,
                    sessionId = sessionId,
                    systemPrompt = systemPrompt,
                    tools = toolExecutor.specs,
                    messages = requestHistory,
                    options = requestOptions,
                ) { event ->
                    when (event) {
                        is StreamEvent.TextDelta -> {
                            textBuf.append(event.text)
                            emitSnapshot(isStreaming = true)
                        }
                        is StreamEvent.ReasoningDelta -> {
                            reasoningBuf.append(event.text)
                            emitSnapshot(isStreaming = true)
                        }
                        is StreamEvent.ThinkingSignatureDelta -> {
                            sigBuf.append(event.signature)
                        }
                        is StreamEvent.ToolCallDelta -> {
                            toolCalls.add(event.call)
                            emitSnapshot(isStreaming = true, force = true)
                        }
                        is StreamEvent.Usage -> {
                            stepUsage = (stepUsage ?: AiUsage()) + event.usage
                            onUsageAdded(event.usage)
                        }
                        is StreamEvent.Finished -> Unit
                    }
                }
            } catch (ce: CancellationException) {
                emitSnapshot(isStreaming = false, force = true)
                throw ce
            } catch (e: Exception) {
                val errorText = e.message?.trim()?.take(400)?.ifBlank { null }
                    ?: e::class.simpleName
                    ?: "Request failed"
                emitSnapshot(isStreaming = false, error = errorText, force = true)
                return
            }

            emitSnapshot(isStreaming = false, force = true)
            if (toolCalls.isEmpty()) return

            for (call in toolCalls) {
                coroutineContext.ensureActive()
                val spec = specsByName[call.name]
                val needsApproval = spec?.requiresApproval == true &&
                    approvalModeProvider() == JsApprovalMode.Ask
                val decision = if (needsApproval) {
                    val args = parseArgumentsObject(call.argumentsJson)
                    onRequestJsApproval(
                        PendingJsApproval(
                            toolCallId = call.id,
                            code = args.optNonNullString("code"),
                            reason = args.optNonNullString("reason"),
                        ),
                    )
                } else {
                    JsApprovalDecision.AllowOnce
                }

                val summary = summarizeArguments(call.argumentsJson)
                val result = if (decision == JsApprovalDecision.Deny) {
                    ToolExecutionResult(
                        output = DENIED_JS_OUTPUT,
                        isError = true,
                        durationMs = 0L,
                    )
                } else {
                    val startedNs = System.nanoTime()
                    try {
                        toolExecutor.execute(call)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        val elapsedMs = (System.nanoTime() - startedNs) / 1_000_000L
                        ToolExecutionResult(
                            output = "Tool error: ${e.message ?: e::class.simpleName ?: "Unknown error"}",
                            isError = true,
                            durationMs = elapsedMs,
                        )
                    }
                }

                working.add(
                    AgentMessage.Tool(
                        id = nextId("tool"),
                        toolCallId = call.id,
                        toolName = call.name,
                        argumentsSummary = summary,
                        output = capOutput(result.output),
                        isError = result.isError,
                        durationMs = result.durationMs,
                        images = result.images,
                    ),
                )
                onMessagesUpdated(working.toList())
            }

            if (step == maxSteps - 1) {
                working.add(
                    AgentMessage.Assistant(
                        id = nextId("asst"),
                        text = "Reached maximum step limit ($maxSteps). Ask to continue if further inspection is needed.",
                        isStreaming = false,
                    ),
                )
                onMessagesUpdated(working.toList())
            }
        }
    }

    private fun capOutput(output: String): String {
        if (output.length <= maxToolOutputChars) return output
        return output.take(maxToolOutputChars) +
            "\n\n[Truncated at $maxToolOutputChars chars. Use pagination or grep to inspect further.]"
    }

    private fun summarizeArguments(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "{}") return ""
        val parsed = runCatching { JSONObject(trimmed) }.getOrNull()
        val summary = if (parsed != null) {
            val keys = parsed.keys()
            val parts = mutableListOf<String>()
            while (keys.hasNext()) {
                val key = keys.next()
                val rawValue = if (parsed.isNull(key)) "null" else parsed.opt(key)?.toString() ?: "null"
                val cleanValue = rawValue.replace(Regex("\\s+"), " ").trim()
                val shortValue = if (cleanValue.length > 36) cleanValue.take(36) + "…" else cleanValue
                parts.add("$key=$shortValue")
            }
            parts.joinToString(", ")
        } else {
            trimmed.replace(Regex("\\s+"), " ")
        }
        return if (summary.length > 80) summary.take(80) + "…" else summary
    }

    private fun nextId(prefix: String): String = "${prefix}_${UUID.randomUUID().toString().take(8)}"

    private companion object {
        const val STREAM_THROTTLE_MS = 40L
        const val DENIED_JS_OUTPUT =
            "User denied JavaScript execution. Continue diagnosing with read-only tools or ask the user."
    }
}
