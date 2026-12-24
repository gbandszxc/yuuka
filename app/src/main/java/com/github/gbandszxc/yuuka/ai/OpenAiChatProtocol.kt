package com.github.gbandszxc.yuuka.ai

import java.io.BufferedReader
import org.json.JSONArray
import org.json.JSONObject

object OpenAiChatProtocol {
    fun buildRequest(
        profile: AiProviderProfile,
        sessionId: String,
        systemPrompt: String,
        tools: List<ToolSpec>,
        messages: List<AgentMessage>,
        options: AiRequestOptions = AiRequestOptions(),
        includeStreamOptions: Boolean = true,
        imageEncoder: (AgentImageAttachment) -> String? = ::encodeAttachmentBase64,
    ): JSONObject {
        val wireMessages = JSONArray()
        if (systemPrompt.isNotBlank()) {
            wireMessages.put(JSONObject().put("role", "system").put("content", systemPrompt))
        }

        val includedImageIds = if (options.allowVision) selectIncludedImageIds(messages) else emptySet()
        val pendingToolImages = mutableListOf<AgentImageAttachment>()

        fun flushToolImages() {
            if (pendingToolImages.isEmpty()) return
            val parts = JSONArray()
            parts.put(JSONObject().put("type", "text").put("text", "Attached image(s) from tool output:"))
            for (img in pendingToolImages) {
                val b64 = imageEncoder(img)
                if (b64 != null) {
                    parts.put(
                        JSONObject()
                            .put("type", "image_url")
                            .put(
                                "image_url",
                                JSONObject()
                                    .put("url", "data:${img.mimeType};base64,$b64")
                                    .put("detail", "auto"),
                            ),
                    )
                }
            }
            pendingToolImages.clear()
            if (parts.length() > 1) {
                wireMessages.put(JSONObject().put("role", "user").put("content", parts))
            }
        }

        for (message in messages) {
            if (message !is AgentMessage.Tool) {
                flushToolImages()
            }
            when (message) {
                is AgentMessage.User -> {
                    val baseText = message.wireText()
                    if (message.images.isEmpty()) {
                        wireMessages.put(
                            JSONObject()
                                .put("role", "user")
                                .put("content", baseText),
                        )
                    } else {
                        val imageParts = mutableListOf<JSONObject>()
                        val notes = mutableListOf<String>()
                        for (img in message.images) {
                            if (!options.allowVision) {
                                notes.add(imageOmittedNote(img, visionDisabled = true))
                            } else if (img.id !in includedImageIds) {
                                notes.add(imageOmittedNote(img, visionDisabled = false))
                            } else {
                                val b64 = imageEncoder(img)
                                if (b64 != null) {
                                    imageParts.add(
                                        JSONObject()
                                            .put("type", "image_url")
                                            .put(
                                                "image_url",
                                                JSONObject()
                                                    .put("url", "data:${img.mimeType};base64,$b64")
                                                    .put("detail", "auto"),
                                            ),
                                    )
                                } else {
                                    notes.add(imageOmittedNote(img, visionDisabled = false))
                                }
                            }
                        }
                        val mergedText = (listOf(baseText).filter { it.isNotBlank() } + notes).joinToString("\n")
                        if (imageParts.isEmpty()) {
                            wireMessages.put(JSONObject().put("role", "user").put("content", mergedText))
                        } else {
                            val parts = JSONArray()
                            if (mergedText.isNotBlank()) {
                                parts.put(JSONObject().put("type", "text").put("text", mergedText))
                            }
                            imageParts.forEach(parts::put)
                            wireMessages.put(JSONObject().put("role", "user").put("content", parts))
                        }
                    }
                }
                is AgentMessage.Assistant -> {
                    if (message.error != null && message.text.isBlank() && message.toolCalls.isEmpty()) {
                        continue
                    }
                    val obj = JSONObject().put("role", "assistant")
                    if (message.toolCalls.isNotEmpty() && message.text.isEmpty()) {
                        obj.put("content", JSONObject.NULL)
                    } else {
                        obj.put("content", message.text)
                    }
                    // DeepSeek Reasoner and compatible models require reasoning_content on tool-calling assistant turns.
                    if (message.reasoning.isNotEmpty() && message.toolCalls.isNotEmpty()) {
                        obj.put("reasoning_content", message.reasoning)
                    }
                    if (message.toolCalls.isNotEmpty()) {
                        val toolCallsJson = JSONArray()
                        for (tc in message.toolCalls) {
                            toolCallsJson.put(
                                JSONObject()
                                    .put("id", tc.id)
                                    .put("type", "function")
                                    .put(
                                        "function",
                                        JSONObject()
                                            .put("name", tc.name)
                                            .put("arguments", tc.argumentsJson.ifBlank { "{}" }),
                                    ),
                            )
                        }
                        obj.put("tool_calls", toolCallsJson)
                    }
                    wireMessages.put(obj)
                }
                is AgentMessage.Tool -> {
                    val notes = mutableListOf<String>()
                    for (img in message.images) {
                        when {
                            !options.allowVision -> notes.add(imageOmittedNote(img, visionDisabled = true))
                            img.id !in includedImageIds -> notes.add(imageOmittedNote(img, visionDisabled = false))
                            // OpenAI Chat and compatible gateways reject image blocks inside role="tool".
                            else -> pendingToolImages.add(img)
                        }
                    }
                    val content = if (notes.isEmpty()) {
                        message.output
                    } else {
                        listOf(message.output).filter { it.isNotBlank() }.plus(notes).joinToString("\n")
                    }
                    wireMessages.put(
                        JSONObject()
                            .put("role", "tool")
                            .put("tool_call_id", message.toolCallId)
                            .put("content", content),
                    )
                }
            }
        }
        flushToolImages()

        val base = JSONObject()
            .put("model", profile.model)
            .put("stream", true)
            .put("messages", wireMessages)

        options.maxTokens?.let { base.put("max_tokens", it) }
        options.temperature?.let { base.put("temperature", it) }

        if (includeStreamOptions) {
            base.put("stream_options", JSONObject().put("include_usage", true))
        }

        if (tools.isNotEmpty()) {
            val toolsJson = JSONArray()
            for (tool in tools) {
                toolsJson.put(
                    JSONObject()
                        .put("type", "function")
                        .put(
                            "function",
                            JSONObject()
                                .put("name", tool.name)
                                .put("description", tool.description)
                                .put("parameters", tool.parametersSchema),
                        ),
                )
            }
            base.put("tools", toolsJson)
        }

        return AiJsonConfig.mergeExtraParams(
            base = base,
            extraRaw = profile.extraParamsJson,
            protectedKeys = setOf("stream", "messages", "tools"),
        )
    }

    fun buildTestRequest(profile: AiProviderProfile): JSONObject {
        val base = JSONObject()
            .put("model", profile.model)
            .put("stream", false)
            .put("max_tokens", 16)
            .put(
                "messages",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("content", "ping"),
                ),
            )
        return AiJsonConfig.mergeExtraParams(
            base = base,
            extraRaw = profile.extraParamsJson,
            protectedKeys = setOf("stream", "messages"),
        )
    }

    fun parseSseStream(reader: BufferedReader, onEvent: (StreamEvent) -> Unit) {
        val parser = newStreamParser()
        forEachSseEvent(reader) { eventName, data ->
            parser.feed(eventName, data, onEvent)
        }
        parser.finish(onEvent)
    }

    fun parseNonStreamingJson(body: String, onEvent: (StreamEvent) -> Unit) {
        val root = JSONObject(body)
        if (root.has("error") && !root.isNull("error")) {
            throw AiHttpException(0, extractJsonErrorMessage(root))
        }
        var finishReason: String? = null
        val choices = root.optJSONArray("choices")
        if (choices != null && choices.length() > 0) {
            val choice = choices.optJSONObject(0)
            if (choice != null) {
                finishReason = choice.optNonNullString("finish_reason").ifBlank { null }
                val message = choice.optJSONObject("message")
                if (message != null) {
                    val reasoning = message.optNonNullString("reasoning_content")
                        .ifEmpty { message.optNonNullString("reasoning") }
                    if (reasoning.isNotEmpty()) {
                        onEvent(StreamEvent.ReasoningDelta(reasoning))
                    }
                    val content = message.optNonNullString("content")
                    if (content.isNotEmpty()) {
                        onEvent(StreamEvent.TextDelta(content))
                    }
                    val toolCalls = message.optJSONArray("tool_calls")
                    if (toolCalls != null) {
                        for (i in 0 until toolCalls.length()) {
                            val tc = toolCalls.optJSONObject(i) ?: continue
                            val fn = tc.optJSONObject("function") ?: continue
                            val name = fn.optNonNullString("name")
                            if (name.isBlank()) continue
                            val id = tc.optNonNullString("id").ifBlank { "call_$i" }
                            val args = fn.optNonNullString("arguments").ifBlank { "{}" }
                            onEvent(StreamEvent.ToolCallDelta(ToolCall(id, name, args)))
                        }
                    }
                }
            }
        }
        root.optJSONObject("usage")?.let { usage ->
            onEvent(StreamEvent.Usage(extractUsage(usage)))
        }
        onEvent(StreamEvent.Finished(finishReason))
    }

    internal fun newStreamParser(): ProtocolStreamParser = ChatStreamParser()

    private class ToolCallBuffer(
        var id: String = "",
        var name: String = "",
        val arguments: StringBuilder = StringBuilder(),
    )

    private class ChatStreamParser : ProtocolStreamParser {
        private val toolBuffers = linkedMapOf<Int, ToolCallBuffer>()
        private var finishReason: String? = null
        private var finishedEmitted = false

        override fun feed(eventName: String, data: String, emit: (StreamEvent) -> Unit): Boolean {
            if (data == "[DONE]") return false
            if (data.isBlank()) return true

            val root = JSONObject(data)
            if (root.has("error") && !root.isNull("error")) {
                throw AiHttpException(0, extractJsonErrorMessage(root))
            }

            root.optJSONObject("usage")?.let { usage ->
                emit(StreamEvent.Usage(extractUsage(usage)))
            }

            val choices = root.optJSONArray("choices") ?: return true
            val choice = choices.optJSONObject(0) ?: return true
            val reason = choice.optNonNullString("finish_reason")
            if (reason.isNotBlank()) {
                finishReason = reason
            }

            val delta = choice.optJSONObject("delta") ?: return true
            val reasoning = delta.optNonNullString("reasoning_content")
                .ifEmpty { delta.optNonNullString("reasoning") }
            if (reasoning.isNotEmpty()) {
                emit(StreamEvent.ReasoningDelta(reasoning))
            }
            val content = delta.optNonNullString("content")
            if (content.isNotEmpty()) {
                emit(StreamEvent.TextDelta(content))
            }

            val toolCalls = delta.optJSONArray("tool_calls")
            if (toolCalls != null) {
                for (i in 0 until toolCalls.length()) {
                    val tc = toolCalls.optJSONObject(i) ?: continue
                    val index = if (tc.has("index") && !tc.isNull("index")) {
                        tc.optInt("index", toolBuffers.size)
                    } else {
                        toolBuffers.size
                    }
                    val buffer = toolBuffers.getOrPut(index) { ToolCallBuffer() }
                    val id = tc.optNonNullString("id")
                    if (id.isNotBlank()) buffer.id = id
                    val fn = tc.optJSONObject("function")
                    if (fn != null) {
                        val name = fn.optNonNullString("name")
                        if (name.isNotBlank()) buffer.name = name
                        val argPart = fn.optNonNullString("arguments")
                        if (argPart.isNotEmpty()) buffer.arguments.append(argPart)
                    }
                }
            }
            return true
        }

        override fun finish(emit: (StreamEvent) -> Unit) {
            if (finishedEmitted) return
            finishedEmitted = true
            for ((index, buffer) in toolBuffers.entries.sortedBy { it.key }) {
                if (buffer.name.isBlank()) continue
                emit(
                    StreamEvent.ToolCallDelta(
                        ToolCall(
                            id = buffer.id.ifBlank { "call_$index" },
                            name = buffer.name,
                            argumentsJson = buffer.arguments.toString().ifBlank { "{}" },
                        ),
                    ),
                )
            }
            toolBuffers.clear()
            emit(StreamEvent.Finished(finishReason))
        }
    }

    private fun extractUsage(usage: JSONObject): AiUsage {
        val details = usage.optJSONObject("prompt_tokens_details")
        val cacheRead = when {
            details != null && !details.isNull("cached_tokens") -> details.optInt("cached_tokens", 0)
            !usage.isNull("prompt_cache_hit_tokens") -> usage.optInt("prompt_cache_hit_tokens", 0)
            !usage.isNull("cache_read_input_tokens") -> usage.optInt("cache_read_input_tokens", 0)
            else -> 0
        }
        val cacheWrite = if (!usage.isNull("cache_creation_input_tokens")) {
            usage.optInt("cache_creation_input_tokens", 0)
        } else {
            0
        }
        return AiUsage(
            inputTokens = usage.optInt("prompt_tokens", 0),
            outputTokens = usage.optInt("completion_tokens", 0),
            cacheReadTokens = cacheRead,
            cacheWriteTokens = cacheWrite,
        )
    }
}
