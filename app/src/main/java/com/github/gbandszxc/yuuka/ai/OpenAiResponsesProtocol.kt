package com.github.gbandszxc.yuuka.ai

import java.io.BufferedReader
import org.json.JSONArray
import org.json.JSONObject

object OpenAiResponsesProtocol {
    fun buildRequest(
        profile: AiProviderProfile,
        sessionId: String,
        systemPrompt: String,
        tools: List<ToolSpec>,
        messages: List<AgentMessage>,
        options: AiRequestOptions = AiRequestOptions(),
        imageEncoder: (AgentImageAttachment) -> String? = ::encodeAttachmentBase64,
    ): JSONObject {
        val input = JSONArray()
        val includedImageIds = if (options.allowVision) selectIncludedImageIds(messages) else emptySet()
        val pendingToolImages = mutableListOf<AgentImageAttachment>()

        fun flushToolImages() {
            if (pendingToolImages.isEmpty()) return
            val parts = JSONArray()
            parts.put(JSONObject().put("type", "input_text").put("text", "Attached image(s) from tool output:"))
            for (img in pendingToolImages) {
                val b64 = imageEncoder(img)
                if (b64 != null) {
                    parts.put(
                        JSONObject()
                            .put("type", "input_image")
                            .put("image_url", "data:${img.mimeType};base64,$b64")
                            .put("detail", "auto"),
                    )
                }
            }
            pendingToolImages.clear()
            if (parts.length() > 1) {
                input.put(JSONObject().put("role", "user").put("content", parts))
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
                        input.put(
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
                                            .put("type", "input_image")
                                            .put("image_url", "data:${img.mimeType};base64,$b64")
                                            .put("detail", "auto"),
                                    )
                                } else {
                                    notes.add(imageOmittedNote(img, visionDisabled = false))
                                }
                            }
                        }
                        val mergedText = (listOf(baseText).filter { it.isNotBlank() } + notes).joinToString("\n")
                        if (imageParts.isEmpty()) {
                            input.put(JSONObject().put("role", "user").put("content", mergedText))
                        } else {
                            val parts = JSONArray()
                            if (mergedText.isNotBlank()) {
                                parts.put(JSONObject().put("type", "input_text").put("text", mergedText))
                            }
                            imageParts.forEach(parts::put)
                            input.put(JSONObject().put("role", "user").put("content", parts))
                        }
                    }
                }
                is AgentMessage.Assistant -> {
                    if (message.error != null && message.text.isBlank() && message.toolCalls.isEmpty()) {
                        continue
                    }
                    if (message.text.isNotBlank()) {
                        input.put(
                            JSONObject()
                                .put("role", "assistant")
                                .put("content", message.text),
                        )
                    }
                    for (tc in message.toolCalls) {
                        input.put(
                            JSONObject()
                                .put("type", "function_call")
                                .put("call_id", tc.id)
                                .put("name", tc.name)
                                .put("arguments", tc.argumentsJson.ifBlank { "{}" }),
                        )
                    }
                }
                is AgentMessage.Tool -> {
                    val notes = mutableListOf<String>()
                    for (img in message.images) {
                        when {
                            !options.allowVision -> notes.add(imageOmittedNote(img, visionDisabled = true))
                            img.id !in includedImageIds -> notes.add(imageOmittedNote(img, visionDisabled = false))
                            else -> pendingToolImages.add(img)
                        }
                    }
                    val output = if (notes.isEmpty()) {
                        message.output
                    } else {
                        listOf(message.output).filter { it.isNotBlank() }.plus(notes).joinToString("\n")
                    }
                    input.put(
                        JSONObject()
                            .put("type", "function_call_output")
                            .put("call_id", message.toolCallId)
                            .put("output", output),
                    )
                }
            }
        }
        flushToolImages()

        val base = JSONObject()
            .put("model", profile.model)
            .put("stream", true)
            .put("store", false)
            .put("input", input)

        if (systemPrompt.isNotBlank()) {
            base.put("instructions", systemPrompt)
        }
        val cacheKeyPrefix = options.cacheKeyPrefix
        if (options.enablePromptCache && !cacheKeyPrefix.isNullOrBlank()) {
            base.put("prompt_cache_key", "$cacheKeyPrefix-$sessionId")
        }
        options.maxTokens?.let { base.put("max_output_tokens", it) }
        options.temperature?.let { base.put("temperature", it) }

        if (tools.isNotEmpty()) {
            val toolsJson = JSONArray()
            for (tool in tools) {
                toolsJson.put(
                    JSONObject()
                        .put("type", "function")
                        .put("name", tool.name)
                        .put("description", tool.description)
                        .put("parameters", tool.parametersSchema),
                )
            }
            base.put("tools", toolsJson)
        }

        return AiJsonConfig.mergeExtraParams(
            base = base,
            extraRaw = profile.extraParamsJson,
            protectedKeys = setOf("stream", "input", "instructions", "tools"),
        )
    }

    fun buildTestRequest(profile: AiProviderProfile): JSONObject {
        val base = JSONObject()
            .put("model", profile.model)
            .put("stream", false)
            .put("store", false)
            .put("max_output_tokens", 16)
            .put(
                "input",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("content", "ping"),
                ),
            )
        return AiJsonConfig.mergeExtraParams(
            base = base,
            extraRaw = profile.extraParamsJson,
            protectedKeys = setOf("stream", "input"),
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
        val output = root.optJSONArray("output")
        if (output != null) {
            for (i in 0 until output.length()) {
                val item = output.optJSONObject(i) ?: continue
                when (item.optNonNullString("type")) {
                    "message" -> {
                        val content = item.optJSONArray("content") ?: continue
                        for (j in 0 until content.length()) {
                            val block = content.optJSONObject(j) ?: continue
                            if (block.optNonNullString("type") == "output_text") {
                                val text = block.optNonNullString("text")
                                if (text.isNotEmpty()) onEvent(StreamEvent.TextDelta(text))
                            }
                        }
                    }
                    "reasoning" -> {
                        val summary = item.optJSONArray("summary") ?: item.optJSONArray("content") ?: continue
                        for (j in 0 until summary.length()) {
                            val block = summary.optJSONObject(j) ?: continue
                            val text = block.optNonNullString("text")
                            if (text.isNotEmpty()) onEvent(StreamEvent.ReasoningDelta(text))
                        }
                    }
                    "function_call" -> {
                        val name = item.optNonNullString("name")
                        if (name.isNotBlank()) {
                            val callId = item.optNonNullString("call_id")
                                .ifBlank { item.optNonNullString("id") }
                                .ifBlank { "call_$i" }
                            val args = item.optNonNullString("arguments").ifBlank { "{}" }
                            onEvent(StreamEvent.ToolCallDelta(ToolCall(callId, name, args)))
                        }
                    }
                }
            }
        }
        root.optJSONObject("usage")?.let { usage ->
            onEvent(StreamEvent.Usage(extractUsage(usage)))
        }
        val status = root.optNonNullString("status").ifBlank { "stop" }
        onEvent(StreamEvent.Finished(if (status == "completed") "stop" else status))
    }

    internal fun newStreamParser(): ProtocolStreamParser = ResponsesStreamParser()

    private class PendingCall(
        var callId: String = "",
        var name: String = "",
        val arguments: StringBuilder = StringBuilder(),
        var finalized: Boolean = false,
    )

    private class ResponsesStreamParser : ProtocolStreamParser {
        private val calls = linkedMapOf<String, PendingCall>()
        private val itemIdToKey = mutableMapOf<String, String>()
        private val outputIndexToKey = mutableMapOf<Int, String>()
        private var finishedEmitted = false

        private fun resolveCall(itemId: String, outputIndex: Int?): Pair<String, PendingCall> {
            val existingKey = (if (itemId.isNotBlank()) itemIdToKey[itemId] else null)
                ?: (if (outputIndex != null) outputIndexToKey[outputIndex] else null)
            val key = existingKey ?: itemId.ifBlank { "idx_${outputIndex ?: calls.size}" }
            if (itemId.isNotBlank()) itemIdToKey[itemId] = key
            if (outputIndex != null) outputIndexToKey[outputIndex] = key
            return key to calls.getOrPut(key) { PendingCall() }
        }

        private fun emitIfReady(key: String, call: PendingCall, emit: (StreamEvent) -> Unit) {
            if (call.finalized || call.name.isBlank()) return
            call.finalized = true
            emit(
                StreamEvent.ToolCallDelta(
                    ToolCall(
                        id = call.callId.ifBlank { key },
                        name = call.name,
                        argumentsJson = call.arguments.toString().ifBlank { "{}" },
                    ),
                ),
            )
        }

        override fun feed(eventName: String, data: String, emit: (StreamEvent) -> Unit): Boolean {
            if (data == "[DONE]") return false
            if (data.isBlank()) return true

            val root = JSONObject(data)
            val type = eventName.ifBlank { root.optNonNullString("type") }
            when (type) {
                "response.output_text.delta" -> {
                    val delta = root.optNonNullString("delta")
                    if (delta.isNotEmpty()) emit(StreamEvent.TextDelta(delta))
                }
                "response.reasoning_summary_text.delta",
                "response.reasoning_text.delta",
                -> {
                    val delta = root.optNonNullString("delta")
                    if (delta.isNotEmpty()) emit(StreamEvent.ReasoningDelta(delta))
                }
                "response.output_item.added" -> {
                    val item = root.optJSONObject("item") ?: return true
                    if (item.optNonNullString("type") != "function_call") return true
                    val outputIndex = if (root.has("output_index") && !root.isNull("output_index")) {
                        root.optInt("output_index")
                    } else {
                        null
                    }
                    val itemId = item.optNonNullString("id")
                    val (_, call) = resolveCall(itemId, outputIndex)
                    val callId = item.optNonNullString("call_id").ifBlank { itemId }
                    if (callId.isNotBlank()) call.callId = callId
                    val name = item.optNonNullString("name")
                    if (name.isNotBlank()) call.name = name
                    val args = item.optNonNullString("arguments")
                    if (args.isNotEmpty() && call.arguments.isEmpty()) call.arguments.append(args)
                }
                "response.function_call_arguments.delta" -> {
                    val outputIndex = if (root.has("output_index") && !root.isNull("output_index")) {
                        root.optInt("output_index")
                    } else {
                        null
                    }
                    val itemId = root.optNonNullString("item_id")
                    val (_, call) = resolveCall(itemId, outputIndex)
                    val delta = root.optNonNullString("delta")
                    if (delta.isNotEmpty()) call.arguments.append(delta)
                }
                "response.function_call_arguments.done" -> {
                    val outputIndex = if (root.has("output_index") && !root.isNull("output_index")) {
                        root.optInt("output_index")
                    } else {
                        null
                    }
                    val itemId = root.optNonNullString("item_id")
                    val (key, call) = resolveCall(itemId, outputIndex)
                    val name = root.optNonNullString("name")
                    if (name.isNotBlank()) call.name = name
                    val args = root.optNonNullString("arguments")
                    if (args.isNotEmpty()) {
                        call.arguments.setLength(0)
                        call.arguments.append(args)
                    }
                    emitIfReady(key, call, emit)
                }
                "response.output_item.done" -> {
                    val item = root.optJSONObject("item") ?: return true
                    if (item.optNonNullString("type") != "function_call") return true
                    val outputIndex = if (root.has("output_index") && !root.isNull("output_index")) {
                        root.optInt("output_index")
                    } else {
                        null
                    }
                    val itemId = item.optNonNullString("id")
                    val (key, call) = resolveCall(itemId, outputIndex)
                    val callId = item.optNonNullString("call_id").ifBlank { itemId }
                    if (callId.isNotBlank()) call.callId = callId
                    val name = item.optNonNullString("name")
                    if (name.isNotBlank()) call.name = name
                    val args = item.optNonNullString("arguments")
                    if (args.isNotEmpty()) {
                        call.arguments.setLength(0)
                        call.arguments.append(args)
                    }
                    emitIfReady(key, call, emit)
                }
                "response.completed" -> {
                    val responseObj = root.optJSONObject("response")
                    responseObj?.optJSONObject("usage")?.let { usage ->
                        emit(StreamEvent.Usage(extractUsage(usage)))
                    }
                    flushPending(emit)
                    if (!finishedEmitted) {
                        finishedEmitted = true
                        emit(StreamEvent.Finished("stop"))
                    }
                }
                "response.failed" -> {
                    val responseObj = root.optJSONObject("response")
                    val message = if (responseObj != null) {
                        extractJsonErrorMessage(responseObj)
                    } else {
                        extractJsonErrorMessage(root)
                    }
                    throw AiHttpException(0, message)
                }
                "error" -> {
                    throw AiHttpException(0, extractJsonErrorMessage(root))
                }
            }
            return true
        }

        private fun flushPending(emit: (StreamEvent) -> Unit) {
            for ((key, call) in calls) {
                emitIfReady(key, call, emit)
            }
        }

        override fun finish(emit: (StreamEvent) -> Unit) {
            flushPending(emit)
            if (!finishedEmitted) {
                finishedEmitted = true
                emit(StreamEvent.Finished("stop"))
            }
        }
    }

    private fun extractUsage(usage: JSONObject): AiUsage {
        val details = usage.optJSONObject("input_tokens_details")
        val cacheRead = if (details != null && !details.isNull("cached_tokens")) {
            details.optInt("cached_tokens", 0)
        } else {
            0
        }
        return AiUsage(
            inputTokens = usage.optInt("input_tokens", 0),
            outputTokens = usage.optInt("output_tokens", 0),
            cacheReadTokens = cacheRead,
        )
    }
}
