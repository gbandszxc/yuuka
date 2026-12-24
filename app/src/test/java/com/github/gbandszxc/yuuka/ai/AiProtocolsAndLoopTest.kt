package com.github.gbandszxc.yuuka.ai

import java.io.BufferedReader
import java.io.StringReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AiProtocolsAndLoopTest {
    private fun sampleProfile(
        protocol: AiApiProtocol,
        extraParamsJson: String = "",
    ): AiProviderProfile = AiProviderProfile(
        id = "p1",
        presetId = "custom",
        name = "Test",
        protocol = protocol,
        baseUrl = "https://api.example.com/v1",
        apiKey = "sk-test-secret",
        model = "test-model",
        extraParamsJson = extraParamsJson,
        updatedAt = 1L,
    )

    private val sampleTools = listOf(
        ToolSpec(
            name = "get_page_state",
            description = "Read page URL and viewport.",
            parametersSchema = JSONObject().put("type", "object").put("properties", JSONObject()),
        ),
        ToolSpec(
            name = "eval_js",
            description = "Run JavaScript.",
            parametersSchema = JSONObject()
                .put("type", "object")
                .put(
                    "properties",
                    JSONObject()
                        .put("code", JSONObject().put("type", "string"))
                        .put("reason", JSONObject().put("type", "string")),
                ),
            requiresApproval = true,
        ),
    )

    private fun countCacheControls(node: Any?): Int = when (node) {
        is JSONObject -> {
            var total = if (node.has("cache_control")) 1 else 0
            val keys = node.keys()
            while (keys.hasNext()) {
                total += countCacheControls(node.opt(keys.next()))
            }
            total
        }
        is JSONArray -> {
            var total = 0
            for (i in 0 until node.length()) {
                total += countCacheControls(node.opt(i))
            }
            total
        }
        else -> 0
    }

    @Test
    fun openAiChatBuildRequestPreservesReasoningAndProtectsKeys() {
        val profile = sampleProfile(
            protocol = AiApiProtocol.OpenAiChat,
            extraParamsJson = """{"temperature":0.2,"stream":false,"messages":[],"tools":[],"nested":{"a":1}}""",
        )
        val messages = listOf(
            AgentMessage.User(id = "u1", text = "check layout", contextHeader = "[url=https://a.test]"),
            AgentMessage.Assistant(
                id = "a1",
                text = "",
                reasoning = "Need viewport state",
                toolCalls = listOf(ToolCall("c1", "get_page_state", "{}")),
            ),
            AgentMessage.Tool(id = "t1", toolCallId = "c1", toolName = "get_page_state", argumentsSummary = "", output = "{\"ok\":true}"),
            AgentMessage.Assistant(id = "a2", text = "Done", reasoning = "Final thought"),
        )

        val req = OpenAiChatProtocol.buildRequest(
            profile = profile,
            sessionId = "sess1",
            systemPrompt = "SYS",
            tools = sampleTools,
            messages = messages,
        )

        assertTrue(req.getBoolean("stream"))
        assertEquals(0.2, req.getDouble("temperature"))
        assertEquals(1, req.getJSONObject("nested").getInt("a"))
        assertEquals(2, req.getJSONArray("tools").length())

        val wireMessages = req.getJSONArray("messages")
        assertEquals("system", wireMessages.getJSONObject(0).getString("role"))
        assertEquals("SYS", wireMessages.getJSONObject(0).getString("content"))
        assertEquals("[url=https://a.test]\n\ncheck layout", wireMessages.getJSONObject(1).getString("content"))
        assertEquals("Need viewport state", wireMessages.getJSONObject(2).getString("reasoning_content"))
        assertTrue(wireMessages.getJSONObject(2).isNull("content"))
        assertEquals("c1", wireMessages.getJSONObject(3).getString("tool_call_id"))
        assertFalse(wireMessages.getJSONObject(4).has("reasoning_content"))
    }

    @Test
    fun openAiChatSseParserAssemblesIndexedToolCallsAndCacheUsage() {
        val sse = """
            : keep-alive

            data: {"choices":[{"delta":{"reasoning_content":"think "}}]}

            data: {"choices":[{"delta":{"reasoning":"more"}}]}

            data: {"choices":[{"delta":{"content":"hi "}}]}

            data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_a","function":{"name":"eval_js","arguments":"{\"code\":"}}]}}]}

            data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"\"1+1\"}"}}]}}]}

            data: {"choices":[{"finish_reason":"tool_calls","delta":{}}],"usage":{"prompt_tokens":100,"completion_tokens":20,"prompt_tokens_details":{"cached_tokens":64}}}

            data: [DONE]

        """.trimIndent()

        val events = mutableListOf<StreamEvent>()
        OpenAiChatProtocol.parseSseStream(BufferedReader(StringReader(sse))) { events.add(it) }

        assertEquals(
            listOf(
                StreamEvent.ReasoningDelta("think "),
                StreamEvent.ReasoningDelta("more"),
                StreamEvent.TextDelta("hi "),
                StreamEvent.Usage(AiUsage(100, 20, cacheReadTokens = 64)),
                StreamEvent.ToolCallDelta(ToolCall("call_a", "eval_js", "{\"code\":\"1+1\"}")),
                StreamEvent.Finished("tool_calls"),
            ),
            events,
        )

        val deepSeekSse = """
            data: {"choices":[{"finish_reason":"stop","delta":{"content":"ok"}}],"usage":{"prompt_tokens":50,"completion_tokens":5,"prompt_cache_hit_tokens":40}}

            data: [DONE]
        """.trimIndent()
        val dsEvents = mutableListOf<StreamEvent>()
        OpenAiChatProtocol.parseSseStream(BufferedReader(StringReader(deepSeekSse))) { dsEvents.add(it) }
        val dsUsage = dsEvents.filterIsInstance<StreamEvent.Usage>().single().usage
        assertEquals(40, dsUsage.cacheReadTokens)
    }

    @Test
    fun openAiResponsesProtocolBuildsStatelessInputAndDeduplicatesToolCalls() {
        val profile = sampleProfile(
            protocol = AiApiProtocol.OpenAiResponses,
            extraParamsJson = """{"reasoning":{"effort":"low"},"stream":false,"input":[],"instructions":"bad","tools":[]}""",
        )
        val messages = listOf(
            AgentMessage.User(id = "u1", text = "inspect"),
            AgentMessage.Assistant(
                id = "a1",
                text = "checking",
                toolCalls = listOf(ToolCall("fc_1", "get_page_state", "{}")),
            ),
            AgentMessage.Tool(id = "t1", toolCallId = "fc_1", toolName = "get_page_state", argumentsSummary = "", output = "ok"),
        )
        val req = OpenAiResponsesProtocol.buildRequest(
            profile = profile,
            sessionId = "s42",
            systemPrompt = "SYS",
            tools = sampleTools,
            messages = messages,
        )
        assertEquals("yuuka-dt-s42", req.getString("prompt_cache_key"))
        assertFalse(req.getBoolean("store"))
        assertTrue(req.getBoolean("stream"))
        assertEquals("SYS", req.getString("instructions"))
        assertEquals("low", req.getJSONObject("reasoning").getString("effort"))
        assertEquals(4, req.getJSONArray("input").length())
        assertEquals("function_call", req.getJSONArray("input").getJSONObject(2).getString("type"))
        assertEquals("function_call_output", req.getJSONArray("input").getJSONObject(3).getString("type"))

        val sse = """
            event: response.reasoning_summary_text.delta
            data: {"type":"response.reasoning_summary_text.delta","delta":"hmm"}

            event: response.output_text.delta
            data: {"type":"response.output_text.delta","delta":"answer "}

            event: response.output_item.added
            data: {"type":"response.output_item.added","output_index":1,"item":{"id":"item_1","type":"function_call","call_id":"call_1","name":"get_page_state","arguments":""}}

            event: response.function_call_arguments.delta
            data: {"type":"response.function_call_arguments.delta","item_id":"item_1","output_index":1,"delta":"{\"a\":"}

            event: response.function_call_arguments.done
            data: {"type":"response.function_call_arguments.done","item_id":"item_1","output_index":1,"arguments":"{\"a\":1}"}

            event: response.output_item.done
            data: {"type":"response.output_item.done","output_index":1,"item":{"id":"item_1","type":"function_call","call_id":"call_1","name":"get_page_state","arguments":"{\"a\":1}"}}

            event: response.completed
            data: {"type":"response.completed","response":{"usage":{"input_tokens":80,"output_tokens":12,"input_tokens_details":{"cached_tokens":32}}}}
        """.trimIndent()

        val events = mutableListOf<StreamEvent>()
        OpenAiResponsesProtocol.parseSseStream(BufferedReader(StringReader(sse))) { events.add(it) }

        val toolCalls = events.filterIsInstance<StreamEvent.ToolCallDelta>()
        assertEquals(1, toolCalls.size)
        assertEquals(ToolCall("call_1", "get_page_state", "{\"a\":1}"), toolCalls.single().call)
        assertEquals(
            AiUsage(inputTokens = 80, outputTokens = 12, cacheReadTokens = 32),
            events.filterIsInstance<StreamEvent.Usage>().single().usage,
        )
        assertEquals(1, events.filterIsInstance<StreamEvent.Finished>().size)
    }

    @Test
    fun anthropicProtocolSetsThreeCacheBreakpointsMergesToolResultsAndCombinesUsage() {
        val profile = sampleProfile(protocol = AiApiProtocol.Anthropic)
        val messages = listOf(
            AgentMessage.User(id = "u1", text = "check"),
            AgentMessage.Assistant(
                id = "a1",
                text = "running two tools",
                reasoning = "deep thought",
                thinkingSignature = "sig_abc",
                toolCalls = listOf(
                    ToolCall("tu_1", "get_page_state", "{}"),
                    ToolCall("tu_2", "eval_js", "{\"code\":\"1+1\"}"),
                ),
            ),
            AgentMessage.Tool(id = "t1", toolCallId = "tu_1", toolName = "get_page_state", argumentsSummary = "", output = "state"),
            AgentMessage.Tool(id = "t2", toolCallId = "tu_2", toolName = "eval_js", argumentsSummary = "", output = "2", isError = false),
        )

        val req = AnthropicProtocol.buildRequest(
            profile = profile,
            sessionId = "s1",
            systemPrompt = "SYS",
            tools = sampleTools,
            messages = messages,
        )
        assertEquals(3, countCacheControls(req))

        val wireMessages = req.getJSONArray("messages")
        assertEquals(3, wireMessages.length())
        assertEquals("user", wireMessages.getJSONObject(0).getString("role"))
        assertEquals("assistant", wireMessages.getJSONObject(1).getString("role"))
        assertEquals("user", wireMessages.getJSONObject(2).getString("role"))

        val assistantContent = wireMessages.getJSONObject(1).getJSONArray("content")
        assertEquals("thinking", assistantContent.getJSONObject(0).getString("type"))
        assertEquals("sig_abc", assistantContent.getJSONObject(0).getString("signature"))
        assertEquals("text", assistantContent.getJSONObject(1).getString("type"))
        assertEquals("tool_use", assistantContent.getJSONObject(2).getString("type"))

        val mergedToolContent = wireMessages.getJSONObject(2).getJSONArray("content")
        assertEquals(2, mergedToolContent.length())
        assertTrue(mergedToolContent.getJSONObject(1).has("cache_control"))

        val sse = """
            event: message_start
            data: {"type":"message_start","message":{"usage":{"input_tokens":120,"cache_read_input_tokens":80,"cache_creation_input_tokens":16}}}

            event: content_block_start
            data: {"type":"content_block_start","index":0,"content_block":{"type":"thinking","thinking":""}}

            event: content_block_delta
            data: {"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"step"}}

            event: content_block_delta
            data: {"type":"content_block_delta","index":0,"delta":{"type":"signature_delta","signature":"sig_1"}}

            event: content_block_stop
            data: {"type":"content_block_stop","index":0}

            event: content_block_start
            data: {"type":"content_block_start","index":1,"content_block":{"type":"tool_use","id":"tu_9","name":"eval_js"}}

            event: content_block_delta
            data: {"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"{\"code\":\"2\"}"}}

            event: content_block_stop
            data: {"type":"content_block_stop","index":1}

            event: message_delta
            data: {"type":"message_delta","delta":{"stop_reason":"tool_use"},"usage":{"output_tokens":33}}

            event: message_stop
            data: {"type":"message_stop"}
        """.trimIndent()

        val events = mutableListOf<StreamEvent>()
        AnthropicProtocol.parseSseStream(BufferedReader(StringReader(sse))) { events.add(it) }

        val usages = events.filterIsInstance<StreamEvent.Usage>()
        assertEquals(1, usages.size)
        assertEquals(AiUsage(120, 33, cacheReadTokens = 80, cacheWriteTokens = 16), usages.single().usage)
        assertEquals(
            ToolCall("tu_9", "eval_js", "{\"code\":\"2\"}"),
            events.filterIsInstance<StreamEvent.ToolCallDelta>().single().call,
        )
        assertEquals("sig_1", events.filterIsInstance<StreamEvent.ThinkingSignatureDelta>().single().signature)
        assertEquals("tool_use", events.filterIsInstance<StreamEvent.Finished>().single().reason)
    }

    @Test
    fun agentLoopRunsMultiStepToolsAndAccumulatesUsage() = runBlocking {
        var callIndex = 0
        val fakeTransport = object : AiStreamTransport {
            override suspend fun stream(
                profile: AiProviderProfile,
                sessionId: String,
                systemPrompt: String,
                tools: List<ToolSpec>,
                messages: List<AgentMessage>,
                options: AiRequestOptions,
                onEvent: suspend (StreamEvent) -> Unit,
            ) {
                callIndex++
                if (callIndex == 1) {
                    onEvent(StreamEvent.TextDelta("Checking "))
                    onEvent(StreamEvent.ToolCallDelta(ToolCall("c1", "get_page_state", "{}")))
                    onEvent(StreamEvent.Usage(AiUsage(10, 5)))
                } else {
                    onEvent(StreamEvent.TextDelta("All good."))
                    onEvent(StreamEvent.Usage(AiUsage(20, 8, cacheReadTokens = 10)))
                }
                onEvent(StreamEvent.Finished("stop"))
            }
        }
        val executor = object : AgentToolExecutor {
            override val specs: List<ToolSpec> = sampleTools
            override suspend fun execute(call: ToolCall): ToolExecutionResult =
                ToolExecutionResult("viewport=390x844", durationMs = 12L)
        }
        var latestMessages: List<AgentMessage> = emptyList()
        var totalUsage = AiUsage()

        AiAgentLoop(fakeTransport).runTurn(
            profile = sampleProfile(AiApiProtocol.OpenAiChat),
            sessionId = "s1",
            systemPrompt = DevToolsAgentPrompts.SYSTEM_PROMPT,
            initialMessages = listOf(AgentMessage.User("u1", "diagnose")),
            toolExecutor = executor,
            approvalGate = ToolApprovalGate { _, _ -> error("Unexpected approval prompt") },
            onMessagesUpdated = { latestMessages = it },
            onUsageAdded = { totalUsage += it },
        )

        assertEquals(2, callIndex)
        assertEquals(AiUsage(30, 13, cacheReadTokens = 10), totalUsage)
        assertEquals(4, latestMessages.size)
        assertEquals("All good.", (latestMessages.last() as AgentMessage.Assistant).text)
        assertFalse((latestMessages.last() as AgentMessage.Assistant).isStreaming)
    }

    @Test
    fun agentLoopHandlesJsApprovalAllowOnceAllowSessionAndDeny() = runBlocking {
        suspend fun runScenario(
            decisions: List<JsApprovalDecision>,
            toolCallsPerStep: List<List<ToolCall>>,
        ): Triple<Int, Int, List<AgentMessage>> {
            var step = 0
            var approvalPrompts = 0
            var executed = 0
            var mode = JsApprovalMode.Ask
            val transport = object : AiStreamTransport {
                override suspend fun stream(
                    profile: AiProviderProfile,
                    sessionId: String,
                    systemPrompt: String,
                    tools: List<ToolSpec>,
                    messages: List<AgentMessage>,
                    options: AiRequestOptions,
                    onEvent: suspend (StreamEvent) -> Unit,
                ) {
                    val calls = toolCallsPerStep.getOrNull(step++).orEmpty()
                    if (calls.isEmpty()) {
                        onEvent(StreamEvent.TextDelta("done"))
                    } else {
                        calls.forEach { onEvent(StreamEvent.ToolCallDelta(it)) }
                    }
                    onEvent(StreamEvent.Finished("stop"))
                }
            }
            val executor = object : AgentToolExecutor {
                override val specs: List<ToolSpec> = sampleTools
                override suspend fun execute(call: ToolCall): ToolExecutionResult {
                    executed++
                    return ToolExecutionResult("ran:${call.id}")
                }
            }
            var messages: List<AgentMessage> = emptyList()
            AiAgentLoop(transport).runTurn(
                profile = sampleProfile(AiApiProtocol.OpenAiChat),
                sessionId = "s",
                systemPrompt = DevToolsAgentPrompts.SYSTEM_PROMPT,
                initialMessages = listOf(AgentMessage.User("u1", "run")),
                toolExecutor = executor,
                approvalGate = ToolApprovalGate { _, _ ->
                    if (mode == JsApprovalMode.AutoAllowSession) {
                        ToolApprovalResult.Allow
                    } else {
                        val decision = decisions[approvalPrompts++]
                        if (decision == JsApprovalDecision.AllowSession) {
                            mode = JsApprovalMode.AutoAllowSession
                        }
                        if (decision == JsApprovalDecision.Deny) {
                            ToolApprovalResult.Deny("User denied JavaScript execution.")
                        } else {
                            ToolApprovalResult.Allow
                        }
                    }
                },
                onMessagesUpdated = { messages = it },
                onUsageAdded = {},
            )
            return Triple(approvalPrompts, executed, messages)
        }

        val (denyPrompts, denyExecuted, denyMsgs) = runScenario(
            decisions = listOf(JsApprovalDecision.Deny),
            toolCallsPerStep = listOf(listOf(ToolCall("j1", "eval_js", "{\"code\":\"x\",\"reason\":\"test\"}"))),
        )
        assertEquals(1, denyPrompts)
        assertEquals(0, denyExecuted)
        val deniedTool = denyMsgs.filterIsInstance<AgentMessage.Tool>().single()
        assertTrue(deniedTool.isError)
        assertTrue(deniedTool.output.contains("denied", ignoreCase = true))

        val (oncePrompts, onceExecuted, _) = runScenario(
            decisions = listOf(JsApprovalDecision.AllowOnce, JsApprovalDecision.AllowOnce),
            toolCallsPerStep = listOf(
                listOf(ToolCall("j1", "eval_js", "{\"code\":\"1\"}")),
                listOf(ToolCall("j2", "eval_js", "{\"code\":\"2\"}")),
            ),
        )
        assertEquals(2, oncePrompts)
        assertEquals(2, onceExecuted)

        val (sessionPrompts, sessionExecuted, _) = runScenario(
            decisions = listOf(JsApprovalDecision.AllowSession),
            toolCallsPerStep = listOf(
                listOf(ToolCall("j1", "eval_js", "{\"code\":\"1\"}")),
                listOf(ToolCall("j2", "eval_js", "{\"code\":\"2\"}")),
            ),
        )
        assertEquals(1, sessionPrompts)
        assertEquals(2, sessionExecuted)
    }

    @Test
    fun agentLoopEnforcesMaxStepsAndHandlesCancellationAndTruncation() = runBlocking {
        val infiniteToolTransport = object : AiStreamTransport {
            override suspend fun stream(
                profile: AiProviderProfile,
                sessionId: String,
                systemPrompt: String,
                tools: List<ToolSpec>,
                messages: List<AgentMessage>,
                options: AiRequestOptions,
                onEvent: suspend (StreamEvent) -> Unit,
            ) {
                onEvent(StreamEvent.ToolCallDelta(ToolCall("c", "get_page_state", "{}")))
                onEvent(StreamEvent.Finished("tool_calls"))
            }
        }
        val longExecutor = object : AgentToolExecutor {
            override val specs: List<ToolSpec> = sampleTools
            override suspend fun execute(call: ToolCall): ToolExecutionResult =
                ToolExecutionResult("x".repeat(200))
        }
        var maxStepMsgs: List<AgentMessage> = emptyList()
        AiAgentLoop(infiniteToolTransport, maxSteps = 2, maxToolOutputChars = 50).runTurn(
            profile = sampleProfile(AiApiProtocol.OpenAiChat),
            sessionId = "s",
            systemPrompt = DevToolsAgentPrompts.SYSTEM_PROMPT,
            initialMessages = listOf(AgentMessage.User("u1", "loop")),
            toolExecutor = longExecutor,
            onMessagesUpdated = { maxStepMsgs = it },
            onUsageAdded = {},
        )
        assertTrue(maxStepMsgs.last() is AgentMessage.Assistant)
        assertTrue((maxStepMsgs.last() as AgentMessage.Assistant).text.contains("maximum step limit"))
        assertTrue(maxStepMsgs.filterIsInstance<AgentMessage.Tool>().first().output.contains("Truncated"))

        val cancellingTransport = object : AiStreamTransport {
            override suspend fun stream(
                profile: AiProviderProfile,
                sessionId: String,
                systemPrompt: String,
                tools: List<ToolSpec>,
                messages: List<AgentMessage>,
                options: AiRequestOptions,
                onEvent: suspend (StreamEvent) -> Unit,
            ) {
                onEvent(StreamEvent.TextDelta("partial"))
                throw CancellationException("user stopped")
            }
        }
        var cancelledMsgs: List<AgentMessage> = emptyList()
        var threwCancellation = false
        try {
            AiAgentLoop(cancellingTransport).runTurn(
                profile = sampleProfile(AiApiProtocol.OpenAiChat),
                sessionId = "s",
                systemPrompt = DevToolsAgentPrompts.SYSTEM_PROMPT,
                initialMessages = listOf(AgentMessage.User("u1", "stop")),
                toolExecutor = longExecutor,
                onMessagesUpdated = { cancelledMsgs = it },
                onUsageAdded = {},
            )
        } catch (_: CancellationException) {
            threwCancellation = true
        }
        assertTrue(threwCancellation)
        val partial = cancelledMsgs.last() as AgentMessage.Assistant
        assertEquals("partial", partial.text)
        assertFalse(partial.isStreaming)
    }

    @Test
    fun devToolsPromptsAreStaticAndGuidesCoverAllTopics() {
        assertFalse(DevToolsAgentPrompts.SYSTEM_PROMPT.contains("$"))
        assertEquals(6, DevToolsAgentPrompts.GUIDE_TOPICS.size)
        for (topic in DevToolsAgentPrompts.GUIDE_TOPICS) {
            assertNotNull(DevToolsAgentPrompts.loadGuide(topic))
        }
        assertNull(DevToolsAgentPrompts.loadGuide("nonexistent"))
    }

    @Test
    fun openCodeRequestsAlwaysIncludeSessionHeaderAndCustomUserAgent() {
        val client = OkHttpAiLlmClient(userAgent = "Yuuka-DevTools/test")
        val openCodeOpenAi = AiProviderProfile(
            id = "oc-1",
            presetId = "opencode_go_openai",
            name = "OpenCode Go",
            protocol = AiApiProtocol.OpenAiChat,
            baseUrl = "https://opencode.ai/inference/go/openai/v1",
            apiKey = "oc_sk_test",
            model = "kimi-k3",
        )
        val openCodeAnthropic = openCodeOpenAi.copy(
            id = "oc-2",
            presetId = "opencode_go_anthropic",
            protocol = AiApiProtocol.Anthropic,
            baseUrl = "https://opencode.ai/inference/go/anthropic",
            model = "qwen3.8-flash",
        )
        val customOpenCode = openCodeOpenAi.copy(
            id = "oc-3",
            presetId = "custom",
            baseUrl = "https://opencode.ai/inference/openai/v1",
        )
        val deepSeek = openCodeOpenAi.copy(
            id = "ds-1",
            presetId = "deepseek",
            baseUrl = "https://api.deepseek.com/v1",
            model = "deepseek-chat",
        )

        for (profile in listOf(openCodeOpenAi, openCodeAnthropic, customOpenCode)) {
            val testReq = client.buildTestRequest(profile, sessionId = "")
            assertEquals("Yuuka-DevTools/test", testReq.header("User-Agent"))
            val testSession = testReq.header("x-opencode-session")
            assertNotNull(testSession)
            assertTrue(testSession.startsWith("ses_") && testSession.length > 4)

            val streamReq = client.buildStreamRequest(
                profile = profile,
                sessionId = "ses_stable123",
                systemPrompt = "sys",
                tools = emptyList(),
                messages = listOf(AgentMessage.User("u1", "hi")),
            )
            assertEquals("Yuuka-DevTools/test", streamReq.header("User-Agent"))
            assertEquals("ses_stable123", streamReq.header("x-opencode-session"))
        }

        val modelsReq = client.buildModelsRequest(openCodeAnthropic)
        assertEquals("https://opencode.ai/inference/go/v1/models", modelsReq.url.toString())
        assertEquals("Bearer oc_sk_test", modelsReq.header("Authorization"))
        assertNull(modelsReq.header("x-api-key"))
        assertTrue(modelsReq.header("x-opencode-session").orEmpty().startsWith("ses_"))

        assertNull(client.buildTestRequest(deepSeek, sessionId = "s1").header("x-opencode-session"))
        assertNull(
            client.buildStreamRequest(
                profile = deepSeek,
                sessionId = "s1",
                systemPrompt = "sys",
                tools = emptyList(),
                messages = listOf(AgentMessage.User("u1", "hi")),
            ).header("x-opencode-session"),
        )
        assertTrue(OkHttpAiLlmClient().buildTestRequest(deepSeek, "s1").header("User-Agent").orEmpty().startsWith("Yuuka/"))
    }

    @Test
    fun protocolsOmitBlankSystemPromptAndApplyRequestOptions() {
        val userOnly = listOf(AgentMessage.User("u1", "summarize"))
        val opts = AiRequestOptions(
            maxTokens = 256,
            temperature = 0.1,
            enablePromptCache = false,
            cacheKeyPrefix = null,
        )

        val chatReq = OpenAiChatProtocol.buildRequest(
            profile = sampleProfile(AiApiProtocol.OpenAiChat),
            sessionId = "s1",
            systemPrompt = "   ",
            tools = emptyList(),
            messages = userOnly,
            options = opts,
        )
        assertEquals(1, chatReq.getJSONArray("messages").length())
        assertEquals("user", chatReq.getJSONArray("messages").getJSONObject(0).getString("role"))
        assertEquals(256, chatReq.getInt("max_tokens"))
        assertEquals(0.1, chatReq.getDouble("temperature"))

        val responsesNoCache = OpenAiResponsesProtocol.buildRequest(
            profile = sampleProfile(AiApiProtocol.OpenAiResponses),
            sessionId = "s9",
            systemPrompt = "",
            tools = emptyList(),
            messages = userOnly,
            options = opts,
        )
        assertFalse(responsesNoCache.has("instructions"))
        assertFalse(responsesNoCache.has("prompt_cache_key"))
        assertEquals(256, responsesNoCache.getInt("max_output_tokens"))
        assertEquals(0.1, responsesNoCache.getDouble("temperature"))

        val responsesCustomCache = OpenAiResponsesProtocol.buildRequest(
            profile = sampleProfile(AiApiProtocol.OpenAiResponses),
            sessionId = "s9",
            systemPrompt = "SYS",
            tools = emptyList(),
            messages = userOnly,
            options = AiRequestOptions(enablePromptCache = true, cacheKeyPrefix = "yuuka-sum"),
        )
        assertEquals("SYS", responsesCustomCache.getString("instructions"))
        assertEquals("yuuka-sum-s9", responsesCustomCache.getString("prompt_cache_key"))

        val anthropicNoCache = AnthropicProtocol.buildRequest(
            profile = sampleProfile(AiApiProtocol.Anthropic),
            sessionId = "s1",
            systemPrompt = "  \n ",
            tools = sampleTools,
            messages = userOnly,
            options = opts,
        )
        assertFalse(anthropicNoCache.has("system"))
        assertEquals(256, anthropicNoCache.getInt("max_tokens"))
        assertEquals(0.1, anthropicNoCache.getDouble("temperature"))
        assertEquals(0, countCacheControls(anthropicNoCache))
    }

    @Test
    fun collectCompletionAggregatesDeltasUsageAndDefaultOptions() = runBlocking {
        var capturedTools: List<ToolSpec>? = null
        var capturedOptions: AiRequestOptions? = null
        val streamed = mutableListOf<String>()
        val transport = object : AiStreamTransport {
            override suspend fun stream(
                profile: AiProviderProfile,
                sessionId: String,
                systemPrompt: String,
                tools: List<ToolSpec>,
                messages: List<AgentMessage>,
                options: AiRequestOptions,
                onEvent: suspend (StreamEvent) -> Unit,
            ) {
                capturedTools = tools
                capturedOptions = options
                onEvent(StreamEvent.ReasoningDelta("plan "))
                onEvent(StreamEvent.TextDelta("hello "))
                onEvent(StreamEvent.TextDelta("world"))
                onEvent(StreamEvent.Usage(AiUsage(10, 4, cacheReadTokens = 2)))
                onEvent(StreamEvent.Usage(AiUsage(5, 6, cacheWriteTokens = 1)))
                onEvent(StreamEvent.Finished("stop"))
            }
        }

        val result = transport.collectCompletion(
            profile = sampleProfile(AiApiProtocol.OpenAiChat),
            sessionId = "cmp-1",
            systemPrompt = "",
            messages = listOf(AgentMessage.User("u1", "hi")),
            onTextDelta = { streamed.add(it) },
        )

        assertEquals(emptyList(), capturedTools)
        assertEquals(AiRequestOptions(enablePromptCache = false, cacheKeyPrefix = null), capturedOptions)
        assertEquals("hello world", result.text)
        assertEquals("plan ", result.reasoning)
        assertEquals(AiUsage(15, 10, cacheReadTokens = 2, cacheWriteTokens = 1), result.usage)
        assertEquals(listOf("hello ", "world"), streamed)
    }

    @Test
    fun jsonExtractorStripsThinkingFencesAndBalancesNestedJson() {
        val wrappedObj = "<THINK>{\"fake\":1}</think>\n```json\n{\"ok\":true,\"nested\":{\"text\":\"a}b\\\"c\\\\\"}}\n```"
        assertEquals("{\"ok\":true,\"nested\":{\"text\":\"a}b\\\"c\\\\\"}}", AiJsonExtractor.stripThinkingAndFences(wrappedObj))
        val parsedObj = AiJsonExtractor.extractObject(wrappedObj)
        assertNotNull(parsedObj)
        assertTrue(parsedObj.getBoolean("ok"))
        assertEquals("a}b\"c\\", parsedObj.getJSONObject("nested").getString("text"))

        val noisyObj = "{unclosed {not json} prefix {\"items\":[1,2]} suffix"
        val extractedFromNoise = AiJsonExtractor.extractObject(noisyObj)
        assertNotNull(extractedFromNoise)
        assertEquals(2, extractedFromNoise.getJSONArray("items").getInt(1))

        val wrappedArr = "<think>draft [9]</think>\n```\n[{\"k\":\"x]y\"}, {\"k\":\"z\"}]\n```"
        val parsedArr = AiJsonExtractor.extractArray(wrappedArr)
        assertNotNull(parsedArr)
        assertEquals(2, parsedArr.length())
        assertEquals("x]y", parsedArr.getJSONObject(0).getString("k"))

        assertNull(AiJsonExtractor.extractObject("<think>{\"hidden\":true}</think>   "))
        assertNull(AiJsonExtractor.extractArray("no array here"))
    }

    @Test
    fun protocolsEncodeMultimodalImagesAndFallbackWhenVisionDisabled() {
        val img = AgentImageAttachment(
            id = "img_1",
            filePath = "/tmp/fake.png",
            mimeType = "image/png",
            width = 100,
            height = 50,
            byteSize = 16,
            source = AgentImageSource.PageScreenshot,
            label = "hero",
        )
        val encoder: (AgentImageAttachment) -> String? = { "QUJD" }
        val messages = listOf(
            AgentMessage.User(id = "u1", text = "check screenshot", images = listOf(img)),
            AgentMessage.Assistant(
                id = "a1",
                text = "",
                toolCalls = listOf(ToolCall("c1", "capture_page_screenshot", "{}")),
            ),
            AgentMessage.Tool(
                id = "t1",
                toolCallId = "c1",
                toolName = "capture_page_screenshot",
                argumentsSummary = "",
                output = "{\"width\":100}",
                images = listOf(img.copy(id = "img_2", label = "logo")),
            ),
        )

        val chatVision = OpenAiChatProtocol.buildRequest(
            profile = sampleProfile(AiApiProtocol.OpenAiChat),
            sessionId = "s1",
            systemPrompt = "SYS",
            tools = sampleTools,
            messages = messages,
            options = AiRequestOptions(allowVision = true),
            imageEncoder = encoder,
        )
        val chatMsgs = chatVision.getJSONArray("messages")
        val chatUserParts = chatMsgs.getJSONObject(1).getJSONArray("content")
        assertEquals("image_url", chatUserParts.getJSONObject(1).getString("type"))
        assertEquals("data:image/png;base64,QUJD", chatUserParts.getJSONObject(1).getJSONObject("image_url").getString("url"))
        assertEquals("{\"width\":100}", chatMsgs.getJSONObject(3).getString("content"))
        val syntheticUser = chatMsgs.getJSONObject(4)
        assertEquals("user", syntheticUser.getString("role"))
        assertEquals("image_url", syntheticUser.getJSONArray("content").getJSONObject(1).getString("type"))

        val chatNoVision = OpenAiChatProtocol.buildRequest(
            profile = sampleProfile(AiApiProtocol.OpenAiChat),
            sessionId = "s1",
            systemPrompt = "SYS",
            tools = sampleTools,
            messages = messages,
            options = AiRequestOptions(allowVision = false),
            imageEncoder = encoder,
        )
        assertTrue(chatNoVision.getJSONArray("messages").getJSONObject(1).getString("content").contains("no vision"))
        assertEquals(4, chatNoVision.getJSONArray("messages").length())

        val respVision = OpenAiResponsesProtocol.buildRequest(
            profile = sampleProfile(AiApiProtocol.OpenAiResponses),
            sessionId = "s1",
            systemPrompt = "SYS",
            tools = sampleTools,
            messages = messages,
            options = AiRequestOptions(allowVision = true),
            imageEncoder = encoder,
        )
        val respInput = respVision.getJSONArray("input")
        assertEquals("input_image", respInput.getJSONObject(0).getJSONArray("content").getJSONObject(1).getString("type"))
        assertEquals("function_call_output", respInput.getJSONObject(2).getString("type"))
        assertEquals("{\"width\":100}", respInput.getJSONObject(2).getString("output"))
        assertEquals("input_image", respInput.getJSONObject(3).getJSONArray("content").getJSONObject(1).getString("type"))

        val anthropicVision = AnthropicProtocol.buildRequest(
            profile = sampleProfile(AiApiProtocol.Anthropic),
            sessionId = "s1",
            systemPrompt = "SYS",
            tools = sampleTools,
            messages = messages,
            options = AiRequestOptions(allowVision = true),
            imageEncoder = encoder,
        )
        val anthMsgs = anthropicVision.getJSONArray("messages")
        assertEquals("image", anthMsgs.getJSONObject(0).getJSONArray("content").getJSONObject(1).getString("type"))
        val toolResultContent = anthMsgs.getJSONObject(2).getJSONArray("content").getJSONObject(0).getJSONArray("content")
        assertEquals("image", toolResultContent.getJSONObject(1).getString("type"))
        assertEquals("QUJD", toolResultContent.getJSONObject(1).getJSONObject("source").getString("data"))

        val manyMsgs = listOf(
            AgentMessage.User(
                id = "u_many",
                text = "many",
                images = (1..8).map { img.copy(id = "m$it", label = "pic$it") },
            ),
        )
        val trimmedIds = selectIncludedImageIds(manyMsgs)
        assertEquals((3..8).map { "m$it" }.toSet(), trimmedIds)
    }

    @Test
    fun extractVisionSupportHintParsesCommonProviderFormats() {
        assertEquals(
            true,
            extractVisionSupportHint(JSONObject("""{"architecture":{"input_modalities":["text","image"]}}""")),
        )
        assertEquals(
            false,
            extractVisionSupportHint(JSONObject("""{"architecture":{"input_modalities":["text"]}}""")),
        )
        assertEquals(
            true,
            extractVisionSupportHint(JSONObject("""{"modalities":{"input":["text","image"]}}""")),
        )
        assertEquals(
            true,
            extractVisionSupportHint(JSONObject("""{"capabilities":{"vision":true}}""")),
        )
        assertEquals(
            false,
            extractVisionSupportHint(JSONObject("""{"vision":false}""")),
        )
        assertNull(extractVisionSupportHint(JSONObject("""{"id":"mystery-model"}""")))
    }
}
