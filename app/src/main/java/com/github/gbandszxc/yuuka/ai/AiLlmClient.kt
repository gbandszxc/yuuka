package com.github.gbandszxc.yuuka.ai

import com.github.gbandszxc.yuuka.BuildConfig
import com.github.gbandszxc.yuuka.data.net.SharedHttp
import com.github.gbandszxc.yuuka.data.net.SharedHttp.readBodyBytesCapped
import java.io.IOException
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

interface AiStreamTransport {
    suspend fun stream(
        profile: AiProviderProfile,
        sessionId: String,
        systemPrompt: String,
        tools: List<ToolSpec>,
        messages: List<AgentMessage>,
        onEvent: suspend (StreamEvent) -> Unit,
    )
}

class OkHttpAiLlmClient(
    baseClient: OkHttpClient = SharedHttp.client,
    private val userAgent: String = "Yuuka-DevTools/${BuildConfig.VERSION_NAME}",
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
            val url = endpointUrl(profile)
            val payload = when (profile.protocol) {
                AiApiProtocol.OpenAiChat -> OpenAiChatProtocol.buildTestRequest(profile)
                AiApiProtocol.OpenAiResponses -> OpenAiResponsesProtocol.buildTestRequest(profile)
                AiApiProtocol.Anthropic -> AnthropicProtocol.buildTestRequest(profile)
            }
            val request = Request.Builder()
                .url(url)
                .applyHeaders(profile, sessionId = "", accept = "application/json")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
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
            val request = Request.Builder()
                .url(AiEndpoints.modelsUrl(profile))
                .applyHeaders(profile, sessionId = "", accept = "application/json")
                .get()
                .build()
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
                            if (id.isNotEmpty()) ids.add(id)
                        }
                    }
                    val models = root.optJSONArray("models")
                    if (models != null) {
                        for (i in 0 until models.length()) {
                            val item = models.optJSONObject(i) ?: continue
                            val id = item.optNonNullString("id")
                                .ifBlank { item.optNonNullString("name") }
                                .trim()
                            if (id.isNotEmpty()) ids.add(id)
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
        includeStreamOptions: Boolean,
        onEvent: suspend (StreamEvent) -> Unit,
    ) {
        val url = endpointUrl(profile)
        val payload = when (profile.protocol) {
            AiApiProtocol.OpenAiChat -> OpenAiChatProtocol.buildRequest(
                profile = profile,
                sessionId = sessionId,
                systemPrompt = systemPrompt,
                tools = tools,
                messages = messages,
                includeStreamOptions = includeStreamOptions,
            )
            AiApiProtocol.OpenAiResponses -> OpenAiResponsesProtocol.buildRequest(
                profile = profile,
                sessionId = sessionId,
                systemPrompt = systemPrompt,
                tools = tools,
                messages = messages,
            )
            AiApiProtocol.Anthropic -> AnthropicProtocol.buildRequest(
                profile = profile,
                sessionId = sessionId,
                systemPrompt = systemPrompt,
                tools = tools,
                messages = messages,
            )
        }

        val request = Request.Builder()
            .url(url)
            .applyHeaders(profile, sessionId, accept = "text/event-stream, application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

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

    private fun endpointUrl(profile: AiProviderProfile): String = when (profile.protocol) {
        AiApiProtocol.OpenAiChat -> AiEndpoints.chatCompletionsUrl(profile.baseUrl)
        AiApiProtocol.OpenAiResponses -> AiEndpoints.responsesUrl(profile.baseUrl)
        AiApiProtocol.Anthropic -> AiEndpoints.anthropicMessagesUrl(profile.baseUrl)
    }

    private fun Request.Builder.applyHeaders(
        profile: AiProviderProfile,
        sessionId: String,
        accept: String,
    ): Request.Builder {
        // OpenCode Go rejects generic HTTP client User-Agent values and tracks prompt cache routing via x-opencode-session.
        header("User-Agent", userAgent)
        header("Accept", accept)
        if (AiEndpoints.isOpenCodeEndpoint(profile) && sessionId.isNotBlank()) {
            header("x-opencode-session", "ses_$sessionId")
        }
        when (profile.protocol) {
            AiApiProtocol.Anthropic -> {
                if (profile.apiKey.isNotBlank()) {
                    header("x-api-key", profile.apiKey)
                }
                header("anthropic-version", AnthropicProtocol.ANTHROPIC_VERSION)
            }
            AiApiProtocol.OpenAiChat,
            AiApiProtocol.OpenAiResponses,
            -> {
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
