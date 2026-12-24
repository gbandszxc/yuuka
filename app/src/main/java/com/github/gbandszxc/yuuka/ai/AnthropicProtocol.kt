package com.github.gbandszxc.yuuka.ai

import java.io.BufferedReader
import org.json.JSONArray
import org.json.JSONObject

object AnthropicProtocol {
    const val ANTHROPIC_VERSION = "2023-06-01"

    fun buildRequest(
        profile: AiProviderProfile,
        sessionId: String,
        systemPrompt: String,
        tools: List<ToolSpec>,
        messages: List<AgentMessage>,
        options: AiRequestOptions = AiRequestOptions(),
        imageEncoder: (AgentImageAttachment) -> String? = ::encodeAttachmentBase64,
    ): JSONObject {
        val wirePairs = mutableListOf<Pair<String, JSONArray>>()
        val includedImageIds = if (options.allowVision) selectIncludedImageIds(messages) else emptySet()
        fun appendBlock(role: String, block: JSONObject) {
            val last = wirePairs.lastOrNull()
            if (last != null && last.first == role) {
                last.second.put(block)
            } else {
                wirePairs.add(role to JSONArray().put(block))
            }
        }

        for (message in messages) {
            when (message) {
                is AgentMessage.User -> {
                    val baseText = message.wireText()
                    if (message.images.isEmpty()) {
                        appendBlock(
                            "user",
                            JSONObject()
                                .put("type", "text")
                                .put("text", baseText),
                        )
                    } else {
                        val imageBlocks = mutableListOf<JSONObject>()
                        val notes = mutableListOf<String>()
                        for (img in message.images) {
                            if (!options.allowVision) {
                                notes.add(imageOmittedNote(img, visionDisabled = true))
                            } else if (img.id !in includedImageIds) {
                                notes.add(imageOmittedNote(img, visionDisabled = false))
                            } else {
                                val b64 = imageEncoder(img)
                                if (b64 != null) {
                                    imageBlocks.add(
                                        JSONObject()
                                            .put("type", "image")
                                            .put(
                                                "source",
                                                JSONObject()
                                                    .put("type", "base64")
                                                    .put("media_type", img.mimeType)
                                                    .put("data", b64),
                                            ),
                                    )
                                } else {
                                    notes.add(imageOmittedNote(img, visionDisabled = false))
                                }
                            }
                        }
                        val mergedText = (listOf(baseText).filter { it.isNotBlank() } + notes).joinToString("\n")
                        if (mergedText.isNotBlank() || imageBlocks.isEmpty()) {
                            appendBlock(
                                "user",
                                JSONObject()
                                    .put("type", "text")
                                    .put("text", mergedText),
                            )
                        }
                        imageBlocks.forEach { appendBlock("user", it) }
                    }
                }
                is AgentMessage.Tool -> {
                    // Anthropic requires consecutive tool results merged into one user turn to preserve role alternation.
                    if (message.images.isEmpty()) {
                        appendBlock(
                            "user",
                            JSONObject()
                                .put("type", "tool_result")
                                .put("tool_use_id", message.toolCallId)
                                .put("content", message.output)
                                .put("is_error", message.isError),
                        )
                    } else {
                        val imageBlocks = mutableListOf<JSONObject>()
                        val notes = mutableListOf<String>()
                        for (img in message.images) {
                            if (!options.allowVision) {
                                notes.add(imageOmittedNote(img, visionDisabled = true))
                            } else if (img.id !in includedImageIds) {
                                notes.add(imageOmittedNote(img, visionDisabled = false))
                            } else {
                                val b64 = imageEncoder(img)
                                if (b64 != null) {
                                    imageBlocks.add(
                                        JSONObject()
                                            .put("type", "image")
                                            .put(
                                                "source",
                                                JSONObject()
                                                    .put("type", "base64")
                                                    .put("media_type", img.mimeType)
                                                    .put("data", b64),
                                            ),
                                    )
                                } else {
                                    notes.add(imageOmittedNote(img, visionDisabled = false))
                                }
                            }
                        }
                        val mergedText = (listOf(message.output).filter { it.isNotBlank() } + notes).joinToString("\n")
                        val content: Any = if (imageBlocks.isEmpty()) {
                            mergedText
                        } else {
                            JSONArray().apply {
                                if (mergedText.isNotBlank()) {
                                    put(JSONObject().put("type", "text").put("text", mergedText))
                                }
                                imageBlocks.forEach(::put)
                            }
                        }
                        appendBlock(
                            "user",
                            JSONObject()
                                .put("type", "tool_result")
                                .put("tool_use_id", message.toolCallId)
                                .put("content", content)
                                .put("is_error", message.isError),
                        )
                    }
                }
                is AgentMessage.Assistant -> {
                    if (message.error != null && message.text.isBlank() && message.toolCalls.isEmpty()) {
                        continue
                    }
                    // Anthropic requires unmodified thinking blocks with their signature when replaying tool turns.
                    if (message.reasoning.isNotBlank() && message.thinkingSignature.isNotBlank()) {
                        appendBlock(
                            "assistant",
                            JSONObject()
                                .put("type", "thinking")
                                .put("thinking", message.reasoning)
                                .put("signature", message.thinkingSignature),
                        )
                    }
                    if (message.text.isNotBlank()) {
                        appendBlock(
                            "assistant",
                            JSONObject()
                                .put("type", "text")
                                .put("text", message.text),
                        )
                    }
                    for (tc in message.toolCalls) {
                        appendBlock(
                            "assistant",
                            JSONObject()
                                .put("type", "tool_use")
                                .put("id", tc.id)
                                .put("name", tc.name)
                                .put("input", parseArgumentsObject(tc.argumentsJson)),
                        )
                    }
                }
            }
        }

        if (options.enablePromptCache) {
            val lastUserPair = wirePairs.lastOrNull { it.first == "user" && it.second.length() > 0 }
            lastUserPair?.second?.optJSONObject(lastUserPair.second.length() - 1)
                ?.put("cache_control", ephemeralCacheControl())
        }

        val wireMessages = JSONArray()
        for ((role, blocks) in wirePairs) {
            wireMessages.put(
                JSONObject()
                    .put("role", role)
                    .put("content", blocks),
            )
        }

        val base = JSONObject()
            .put("model", profile.model)
            .put("max_tokens", options.maxTokens ?: 4096)
            .put("stream", true)
            .put("messages", wireMessages)

        options.temperature?.let { base.put("temperature", it) }

        if (systemPrompt.isNotBlank()) {
            val systemBlock = JSONObject()
                .put("type", "text")
                .put("text", systemPrompt)
            if (options.enablePromptCache) {
                systemBlock.put("cache_control", ephemeralCacheControl())
            }
            base.put("system", JSONArray().put(systemBlock))
        }

        if (tools.isNotEmpty()) {
            val toolsJson = JSONArray()
            for ((index, tool) in tools.withIndex()) {
                val obj = JSONObject()
                    .put("name", tool.name)
                    .put("description", tool.description)
                    .put("input_schema", tool.parametersSchema)
                if (options.enablePromptCache && index == tools.lastIndex) {
                    obj.put("cache_control", ephemeralCacheControl())
                }
                toolsJson.put(obj)
            }
            base.put("tools", toolsJson)
        }

        return AiJsonConfig.mergeExtraParams(
            base = base,
            extraRaw = profile.extraParamsJson,
            protectedKeys = setOf("stream", "messages", "system", "tools"),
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
        if (root.optNonNullString("type") == "error" || (root.has("error") && !root.isNull("error"))) {
            throw AiHttpException(0, extractJsonErrorMessage(root))
        }
        val content = root.optJSONArray("content")
        if (content != null) {
            for (i in 0 until content.length()) {
                val block = content.optJSONObject(i) ?: continue
                when (block.optNonNullString("type")) {
                    "thinking" -> {
                        val thinking = block.optNonNullString("thinking")
                        if (thinking.isNotEmpty()) onEvent(StreamEvent.ReasoningDelta(thinking))
                        val signature = block.optNonNullString("signature")
                        if (signature.isNotEmpty()) onEvent(StreamEvent.ThinkingSignatureDelta(signature))
                    }
                    "text" -> {
                        val text = block.optNonNullString("text")
                        if (text.isNotEmpty()) onEvent(StreamEvent.TextDelta(text))
                    }
                    "tool_use" -> {
                        val name = block.optNonNullString("name")
                        if (name.isNotBlank()) {
                            val id = block.optNonNullString("id").ifBlank { "toolu_$i" }
                            val inputJson = block.optJSONObject("input")?.toString() ?: "{}"
                            onEvent(StreamEvent.ToolCallDelta(ToolCall(id, name, inputJson)))
                        }
                    }
                }
            }
        }
        root.optJSONObject("usage")?.let { usage ->
            onEvent(
                StreamEvent.Usage(
                    AiUsage(
                        inputTokens = usage.optInt("input_tokens", 0),
                        outputTokens = usage.optInt("output_tokens", 0),
                        cacheReadTokens = usage.optInt("cache_read_input_tokens", 0),
                        cacheWriteTokens = usage.optInt("cache_creation_input_tokens", 0),
                    ),
                ),
            )
        }
        onEvent(StreamEvent.Finished(root.optNonNullString("stop_reason").ifBlank { null }))
    }

    internal fun newStreamParser(): ProtocolStreamParser = AnthropicStreamParser()

    private class BlockBuffer(
        val type: String,
        val id: String = "",
        val name: String = "",
        val jsonArgs: StringBuilder = StringBuilder(),
    )

    private class AnthropicStreamParser : ProtocolStreamParser {
        private val activeBlocks = linkedMapOf<Int, BlockBuffer>()
        private var inputTokens = 0
        private var outputTokens = 0
        private var cacheReadTokens = 0
        private var cacheWriteTokens = 0
        private var hasUsage = false
        private var usageEmitted = false
        private var stopReason: String? = null
        private var finishedEmitted = false

        private fun emitUsageIfPending(emit: (StreamEvent) -> Unit) {
            if (!hasUsage || usageEmitted) return
            usageEmitted = true
            emit(
                StreamEvent.Usage(
                    AiUsage(
                        inputTokens = inputTokens,
                        outputTokens = outputTokens,
                        cacheReadTokens = cacheReadTokens,
                        cacheWriteTokens = cacheWriteTokens,
                    ),
                ),
            )
        }

        private fun flushBlock(index: Int, buffer: BlockBuffer, emit: (StreamEvent) -> Unit) {
            if (buffer.type == "tool_use" && buffer.name.isNotBlank()) {
                emit(
                    StreamEvent.ToolCallDelta(
                        ToolCall(
                            id = buffer.id.ifBlank { "toolu_$index" },
                            name = buffer.name,
                            argumentsJson = buffer.jsonArgs.toString().ifBlank { "{}" },
                        ),
                    ),
                )
            }
        }

        override fun feed(eventName: String, data: String, emit: (StreamEvent) -> Unit): Boolean {
            if (data == "[DONE]") return false
            if (data.isBlank()) return true

            val root = JSONObject(data)
            val type = eventName.ifBlank { root.optNonNullString("type") }
            when (type) {
                "message_start" -> {
                    val usage = root.optJSONObject("message")?.optJSONObject("usage") ?: return true
                    inputTokens = usage.optInt("input_tokens", 0)
                    cacheReadTokens = usage.optInt("cache_read_input_tokens", 0)
                    cacheWriteTokens = usage.optInt("cache_creation_input_tokens", 0)
                    hasUsage = true
                }
                "content_block_start" -> {
                    val index = root.optInt("index", activeBlocks.size)
                    val block = root.optJSONObject("content_block") ?: return true
                    val blockType = block.optNonNullString("type")
                    val id = block.optNonNullString("id")
                    val name = block.optNonNullString("name")
                    activeBlocks[index] = BlockBuffer(blockType, id, name)
                    when (blockType) {
                        "text" -> {
                            val initial = block.optNonNullString("text")
                            if (initial.isNotEmpty()) emit(StreamEvent.TextDelta(initial))
                        }
                        "thinking" -> {
                            val initial = block.optNonNullString("thinking")
                            if (initial.isNotEmpty()) emit(StreamEvent.ReasoningDelta(initial))
                            val sig = block.optNonNullString("signature")
                            if (sig.isNotEmpty()) emit(StreamEvent.ThinkingSignatureDelta(sig))
                        }
                    }
                }
                "content_block_delta" -> {
                    val index = root.optInt("index", 0)
                    val delta = root.optJSONObject("delta") ?: return true
                    when (delta.optNonNullString("type")) {
                        "text_delta" -> {
                            val text = delta.optNonNullString("text")
                            if (text.isNotEmpty()) emit(StreamEvent.TextDelta(text))
                        }
                        "thinking_delta" -> {
                            val thinking = delta.optNonNullString("thinking")
                            if (thinking.isNotEmpty()) emit(StreamEvent.ReasoningDelta(thinking))
                        }
                        "signature_delta" -> {
                            val signature = delta.optNonNullString("signature")
                            if (signature.isNotEmpty()) emit(StreamEvent.ThinkingSignatureDelta(signature))
                        }
                        "input_json_delta" -> {
                            val part = delta.optNonNullString("partial_json")
                            if (part.isNotEmpty()) {
                                activeBlocks[index]?.jsonArgs?.append(part)
                            }
                        }
                    }
                }
                "content_block_stop" -> {
                    val index = root.optInt("index", 0)
                    val block = activeBlocks.remove(index) ?: return true
                    flushBlock(index, block, emit)
                }
                "message_delta" -> {
                    val delta = root.optJSONObject("delta")
                    val reason = delta?.optNonNullString("stop_reason").orEmpty()
                    if (reason.isNotBlank()) stopReason = reason
                    root.optJSONObject("usage")?.let { usage ->
                        outputTokens = usage.optInt("output_tokens", outputTokens)
                        if (!usage.isNull("input_tokens")) {
                            inputTokens = usage.optInt("input_tokens", inputTokens)
                        }
                        if (!usage.isNull("cache_read_input_tokens")) {
                            cacheReadTokens = usage.optInt("cache_read_input_tokens", cacheReadTokens)
                        }
                        if (!usage.isNull("cache_creation_input_tokens")) {
                            cacheWriteTokens = usage.optInt("cache_creation_input_tokens", cacheWriteTokens)
                        }
                        hasUsage = true
                    }
                    emitUsageIfPending(emit)
                }
                "message_stop" -> {
                    emitUsageIfPending(emit)
                    if (!finishedEmitted) {
                        finishedEmitted = true
                        emit(StreamEvent.Finished(stopReason))
                    }
                }
                "error" -> {
                    throw AiHttpException(0, extractJsonErrorMessage(root))
                }
            }
            return true
        }

        override fun finish(emit: (StreamEvent) -> Unit) {
            for ((index, block) in activeBlocks.entries.sortedBy { it.key }) {
                flushBlock(index, block, emit)
            }
            activeBlocks.clear()
            emitUsageIfPending(emit)
            if (!finishedEmitted) {
                finishedEmitted = true
                emit(StreamEvent.Finished(stopReason))
            }
        }
    }

    private fun ephemeralCacheControl(): JSONObject = JSONObject().put("type", "ephemeral")
}
