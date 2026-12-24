package com.github.gbandszxc.yuuka.ai

import com.github.gbandszxc.yuuka.BuildConfig
import com.github.gbandszxc.yuuka.data.net.SharedHttp
import com.github.gbandszxc.yuuka.data.net.SharedHttp.readBodyBytesCapped
import java.io.File
import java.io.IOException
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

data class AiRequestOptions(
    val maxTokens: Int? = null,
    val temperature: Double? = null,
    val enablePromptCache: Boolean = true,
    val cacheKeyPrefix: String? = "yuuka-dt",
    val allowVision: Boolean = false,
)

interface AiStreamTransport {
    suspend fun stream(
        profile: AiProviderProfile,
        sessionId: String,
        systemPrompt: String,
        tools: List<ToolSpec>,
        messages: List<AgentMessage>,
        options: AiRequestOptions = AiRequestOptions(),
        onEvent: suspend (StreamEvent) -> Unit,
    )
}

class OkHttpAiLlmClient(
    baseClient: OkHttpClient = SharedHttp.client,
    private val userAgent: String = "Yuuka/${BuildConfig.VERSION_NAME}",
) : AiStreamTransport {
    private val streamClient = baseClient.newBuilder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val probeClient = baseClient.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    override suspend fun stream(
        profile: AiProviderProfile,
        sessionId: String,
        systemPrompt: String,
        tools: List<ToolSpec>,
        messages: List<AgentMessage>,
        options: AiRequestOptions,
        onEvent: suspend (StreamEvent) -> Unit,
    ) {
        withContext(Dispatchers.IO) {
            try {
                executeStreamAttempt(
                    profile = profile,
                    sessionId = sessionId,
                    systemPrompt = systemPrompt,
                    tools = tools,
                    messages = messages,
                    options = options,
                    includeStreamOptions = true,
                    onEvent = onEvent,
                )
            } catch (e: AiHttpException) {
                val shouldRetryWithoutStreamOptions =
                    profile.protocol == AiApiProtocol.OpenAiChat &&
                        e.statusCode == 400 &&
                        e.message.orEmpty().contains("stream_options", ignoreCase = true)
                if (!shouldRetryWithoutStreamOptions) throw e
                executeStreamAttempt(
                    profile = profile,
                    sessionId = sessionId,
                    systemPrompt = systemPrompt,
                    tools = tools,
                    messages = messages,
                    options = options,
                    includeStreamOptions = false,
                    onEvent = onEvent,
                )
            }
        }
    }

    suspend fun testConnection(profile: AiProviderProfile): Result<String> {
        if (profile.baseUrl.isBlank()) {
            return Result.failure(IllegalArgumentException("Base URL is required"))
        }
        if (profile.model.isBlank()) {
            return Result.failure(IllegalArgumentException("Model is required"))
        }
        return withContext(Dispatchers.IO) {
            val testSessionId = "test_${UUID.randomUUID().toString().replace("-", "")}"
            val request = buildTestRequest(profile, testSessionId)
            val call = probeClient.newCall(request)
            val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { if (it != null) call.cancel() }
            val startedNs = System.nanoTime()
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        val rawBody = readErrorBody(response)
                        return@withContext Result.failure(
                            AiHttpException(response.code, extractSafeErrorMessage(response.code, rawBody, profile.apiKey)),
                        )
                    }
                    val latencyMs = (System.nanoTime() - startedNs) / 1_000_000L
                    Result.success("OK (${latencyMs}ms)")
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: IOException) {
                coroutineContext.ensureActive()
                Result.failure(e)
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                cancelHandle?.dispose()
            }
        }
    }

    suspend fun fetchModels(profile: AiProviderProfile): Result<List<String>> {
        if (profile.baseUrl.isBlank()) {
            return Result.failure(IllegalArgumentException("Base URL is required"))
        }
        return withContext(Dispatchers.IO) {
            val request = buildModelsRequest(profile)
            val call = probeClient.newCall(request)
            val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { if (it != null) call.cancel() }
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        val rawBody = readErrorBody(response)
                        val msg = extractSafeErrorMessage(response.code, rawBody, profile.apiKey)
                        return@withContext Result.failure(AiHttpException(response.code, msg))
                    }
                    val rawBody = readCappedUtf8(response.readBodyBytesCapped(MAX_MODELS_BYTES))
                    val root = JSONObject(rawBody)
                    val ids = mutableListOf<String>()
                    val data = root.optJSONArray("data")
                    if (data != null) {
                        for (i in 0 until data.length()) {
                            val item = data.optJSONObject(i) ?: continue
                            val id = item.optNonNullString("id").trim()
                            if (id.isNotEmpty()) {
                                ids.add(id)
                                extractVisionSupportHint(item)?.let { supported ->
                                    AiModelCapabilities.recordRemoteHint(id, supported)
                                }
                            }
                        }
                    }
                    val models = root.optJSONArray("models")
                    if (models != null) {
                        for (i in 0 until models.length()) {
                            val item = models.optJSONObject(i) ?: continue
                            val id = item.optNonNullString("id")
                                .ifBlank { item.optNonNullString("name") }
                                .trim()
                            if (id.isNotEmpty()) {
                                ids.add(id)
                                extractVisionSupportHint(item)?.let { supported ->
                                    AiModelCapabilities.recordRemoteHint(id, supported)
                                }
                            }
                        }
                    }
                    Result.success(ids.distinct().sorted())
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: IOException) {
                coroutineContext.ensureActive()
                Result.failure(e)
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                cancelHandle?.dispose()
            }
        }
    }

    private suspend fun executeStreamAttempt(
        profile: AiProviderProfile,
        sessionId: String,
        systemPrompt: String,
        tools: List<ToolSpec>,
        messages: List<AgentMessage>,
        options: AiRequestOptions,
        includeStreamOptions: Boolean,
        onEvent: suspend (StreamEvent) -> Unit,
    ) {
        val request = buildStreamRequest(
            profile = profile,
            sessionId = sessionId,
            systemPrompt = systemPrompt,
            tools = tools,
            messages = messages,
            options = options,
            includeStreamOptions = includeStreamOptions,
        )

        val call = streamClient.newCall(request)
        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { if (it != null) call.cancel() }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    val rawBody = readErrorBody(response)
                    throw AiHttpException(
                        statusCode = response.code,
                        message = extractSafeErrorMessage(response.code, rawBody, profile.apiKey),
                    )
                }
                val contentType = response.header("Content-Type").orEmpty()
                val body = response.body ?: throw AiHttpException(response.code, "Empty response body")
                if (contentType.contains("application/json", ignoreCase = true) &&
                    !contentType.contains("text/event-stream", ignoreCase = true)
                ) {
                    val rawJson = readCappedUtf8(response.readBodyBytesCapped(MAX_NON_STREAM_BYTES))
                    val events = mutableListOf<StreamEvent>()
                    when (profile.protocol) {
                        AiApiProtocol.OpenAiChat -> OpenAiChatProtocol.parseNonStreamingJson(rawJson) { events.add(it) }
                        AiApiProtocol.OpenAiResponses -> OpenAiResponsesProtocol.parseNonStreamingJson(rawJson) { events.add(it) }
                        AiApiProtocol.Anthropic -> AnthropicProtocol.parseNonStreamingJson(rawJson) { events.add(it) }
                    }
                    for (ev in events) {
                        coroutineContext.ensureActive()
                        onEvent(ev)
                    }
                    return
                }

                val parser = when (profile.protocol) {
                    AiApiProtocol.OpenAiChat -> OpenAiChatProtocol.newStreamParser()
                    AiApiProtocol.OpenAiResponses -> OpenAiResponsesProtocol.newStreamParser()
                    AiApiProtocol.Anthropic -> AnthropicProtocol.newStreamParser()
                }
                val pending = mutableListOf<StreamEvent>()
                body.byteStream().bufferedReader(Charsets.UTF_8).use { reader ->
                    var currentEvent = ""
                    val dataLines = mutableListOf<String>()

                    suspend fun dispatch(): Boolean {
                        if (dataLines.isEmpty()) {
                            currentEvent = ""
                            return true
                        }
                        val data = dataLines.joinToString("\n")
                        val eventName = currentEvent
                        currentEvent = ""
                        dataLines.clear()
                        pending.clear()
                        val shouldContinue = parser.feed(eventName, data) { pending.add(it) }
                        for (ev in pending) {
                            coroutineContext.ensureActive()
                            onEvent(ev)
                        }
                        return shouldContinue
                    }

                    var running = true
                    while (running) {
                        coroutineContext.ensureActive()
                        val rawLine = reader.readLine() ?: break
                        val line = rawLine.trimEnd('\r')
                        when {
                            line.isEmpty() -> running = dispatch()
                            line.startsWith(":") -> continue
                            line.startsWith("event:") -> {
                                currentEvent = line.substring(6).removePrefix(" ").trim()
                            }
                            line.startsWith("data:") -> {
                                dataLines.add(line.substring(5).removePrefix(" "))
                            }
                        }
                    }
                    if (running) {
                        dispatch()
                    }
                }
                pending.clear()
                parser.finish { pending.add(it) }
                for (ev in pending) {
                    coroutineContext.ensureActive()
                    onEvent(ev)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: IOException) {
            coroutineContext.ensureActive()
            throw e
        } finally {
            cancelHandle?.dispose()
        }
    }

    internal fun buildStreamRequest(
        profile: AiProviderProfile,
        sessionId: String,
        systemPrompt: String,
        tools: List<ToolSpec>,
        messages: List<AgentMessage>,
        options: AiRequestOptions = AiRequestOptions(),
        includeStreamOptions: Boolean = true,
    ): Request {
        val url = endpointUrl(profile)
        val payload = when (profile.protocol) {
            AiApiProtocol.OpenAiChat -> OpenAiChatProtocol.buildRequest(
                profile = profile,
                sessionId = sessionId,
                systemPrompt = systemPrompt,
                tools = tools,
                messages = messages,
                options = options,
                includeStreamOptions = includeStreamOptions,
            )
            AiApiProtocol.OpenAiResponses -> OpenAiResponsesProtocol.buildRequest(
                profile = profile,
                sessionId = sessionId,
                systemPrompt = systemPrompt,
                tools = tools,
                messages = messages,
                options = options,
            )
            AiApiProtocol.Anthropic -> AnthropicProtocol.buildRequest(
                profile = profile,
                sessionId = sessionId,
                systemPrompt = systemPrompt,
                tools = tools,
                messages = messages,
                options = options,
            )
        }
        return Request.Builder()
            .url(url)
            .applyHeaders(profile, sessionId, accept = "text/event-stream, application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
    }

    internal fun buildTestRequest(profile: AiProviderProfile, sessionId: String): Request {
        val url = endpointUrl(profile)
        val payload = when (profile.protocol) {
            AiApiProtocol.OpenAiChat -> OpenAiChatProtocol.buildTestRequest(profile)
            AiApiProtocol.OpenAiResponses -> OpenAiResponsesProtocol.buildTestRequest(profile)
            AiApiProtocol.Anthropic -> AnthropicProtocol.buildTestRequest(profile)
        }
        return Request.Builder()
            .url(url)
            .applyHeaders(profile, sessionId = sessionId, accept = "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
    }

    internal fun buildModelsRequest(profile: AiProviderProfile): Request =
        Request.Builder()
            .url(AiEndpoints.modelsUrl(profile))
            .applyHeaders(
                profile = profile,
                sessionId = "",
                accept = "application/json",
                preferBearerForOpenCode = true,
            )
            .get()
            .build()

    private fun endpointUrl(profile: AiProviderProfile): String = when (profile.protocol) {
        AiApiProtocol.OpenAiChat -> AiEndpoints.chatCompletionsUrl(profile.baseUrl)
        AiApiProtocol.OpenAiResponses -> AiEndpoints.responsesUrl(profile.baseUrl)
        AiApiProtocol.Anthropic -> AiEndpoints.anthropicMessagesUrl(profile.baseUrl)
    }

    private fun Request.Builder.applyHeaders(
        profile: AiProviderProfile,
        sessionId: String,
        accept: String,
        preferBearerForOpenCode: Boolean = false,
    ): Request.Builder {
        // OpenCode Go rejects generic HTTP client User-Agent values and requires x-opencode-session on inference requests.
        val isOpenCode = AiEndpoints.isOpenCodeEndpoint(profile)
        header("User-Agent", userAgent)
        header("Accept", accept)
        if (isOpenCode) {
            header("x-opencode-session", formatOpenCodeSessionHeader(sessionId))
        }
        when {
            preferBearerForOpenCode && isOpenCode -> {
                if (profile.apiKey.isNotBlank()) {
                    header("Authorization", "Bearer ${profile.apiKey}")
                }
            }
            profile.protocol == AiApiProtocol.Anthropic -> {
                if (profile.apiKey.isNotBlank()) {
                    header("x-api-key", profile.apiKey)
                }
                header("anthropic-version", AnthropicProtocol.ANTHROPIC_VERSION)
            }
            else -> {
                if (profile.apiKey.isNotBlank()) {
                    header("Authorization", "Bearer ${profile.apiKey}")
                }
            }
        }
        return this
    }

    private fun readErrorBody(response: okhttp3.Response): String =
        runCatching { readCappedUtf8(response.readBodyBytesCapped(MAX_ERROR_BYTES)) }
            .getOrDefault("")

    private fun readCappedUtf8(bytes: ByteArray): String = String(bytes, Charsets.UTF_8)

    private fun extractSafeErrorMessage(statusCode: Int, rawBody: String, apiKey: String): String {
        val parsed = runCatching {
            val root = JSONObject(rawBody)
            extractJsonErrorMessage(root)
        }.getOrNull()
        val rawFallback = rawBody.replace(Regex("\\s+"), " ").trim()
        var message = parsed?.takeIf { it.isNotBlank() && it != "Upstream stream error" }
            ?: rawFallback.ifBlank { "HTTP $statusCode" }
        if (apiKey.length >= 4 && message.contains(apiKey)) {
            message = message.replace(apiKey, "***")
        }
        return if (message.length > 400) message.take(400) + "…" else message
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        const val MAX_ERROR_BYTES = 64L * 1024L
        const val MAX_MODELS_BYTES = 2L * 1024L * 1024L
        const val MAX_NON_STREAM_BYTES = 4L * 1024L * 1024L
    }
}

internal fun formatOpenCodeSessionHeader(sessionId: String): String {
    val clean = sessionId.trim().removePrefix("ses_")
    return "ses_${clean.ifEmpty { UUID.randomUUID().toString().replace("-", "") }}"
}

private const val MAX_INLINE_IMAGE_BYTES = 4L * 1024L * 1024L
internal const val MAX_INCLUDED_IMAGES = 6

internal fun encodeAttachmentBase64(attachment: AgentImageAttachment): String? {
    val file = File(attachment.filePath)
    if (!file.isFile || file.length() <= 0L || file.length() > MAX_INLINE_IMAGE_BYTES) return null
    return runCatching { Base64.getEncoder().encodeToString(file.readBytes()) }.getOrNull()
}

internal fun selectIncludedImageIds(
    messages: List<AgentMessage>,
    maxImages: Int = MAX_INCLUDED_IMAGES,
): Set<String> {
    if (maxImages <= 0) return emptySet()
    val orderedIds = ArrayList<String>()
    for (message in messages) {
        val imgs = when (message) {
            is AgentMessage.User -> message.images
            is AgentMessage.Tool -> message.images
            is AgentMessage.Assistant -> emptyList()
        }
        for (img in imgs) orderedIds.add(img.id)
    }
    return if (orderedIds.size <= maxImages) {
        orderedIds.toSet()
    } else {
        orderedIds.subList(orderedIds.size - maxImages, orderedIds.size).toSet()
    }
}

internal fun imageOmittedNote(attachment: AgentImageAttachment, visionDisabled: Boolean): String {
    val name = attachment.label.ifBlank { attachment.source.name }
    return if (visionDisabled) {
        "[Image omitted (model has no vision): $name]"
    } else {
        "[Earlier image omitted: $name (${attachment.width}x${attachment.height})]"
    }
}

internal fun extractVisionSupportHint(item: JSONObject): Boolean? {
    val archModalities = item.optJSONObject("architecture")?.optJSONArray("input_modalities")
    if (archModalities != null && archModalities.length() > 0) {
        return jsonArrayContainsImage(archModalities)
    }
    val modalitiesInput = item.optJSONObject("modalities")?.optJSONArray("input")
    if (modalitiesInput != null && modalitiesInput.length() > 0) {
        return jsonArrayContainsImage(modalitiesInput)
    }
    val capabilities = item.optJSONObject("capabilities")
    if (capabilities != null) {
        if (capabilities.has("vision") && !capabilities.isNull("vision")) {
            return capabilities.optBoolean("vision")
        }
        if (capabilities.has("image_input") && !capabilities.isNull("image_input")) {
            return capabilities.optBoolean("image_input")
        }
    }
    if (item.has("vision") && !item.isNull("vision")) {
        return item.optBoolean("vision")
    }
    return null
}

private fun jsonArrayContainsImage(array: org.json.JSONArray): Boolean {
    for (i in 0 until array.length()) {
        if (array.optString(i).equals("image", ignoreCase = true)) return true
    }
    return false
}
