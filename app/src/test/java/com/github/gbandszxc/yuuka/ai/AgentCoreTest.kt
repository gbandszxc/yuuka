package com.github.gbandszxc.yuuka.ai

import com.github.gbandszxc.yuuka.browser.DevToolsNetworkEntry
import com.github.gbandszxc.yuuka.plugin.ConsoleLogEntry
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

class AgentCoreTest {
    private val tempDir: File = Files.createTempDirectory("yuuka-agent-core-").toFile()

    @AfterTest
    fun cleanup() {
        tempDir.deleteRecursively()
    }

    private fun testProfile() = AiProviderProfile(
        id = "p1",
        presetId = "custom",
        name = "Test",
        protocol = AiApiProtocol.OpenAiChat,
        baseUrl = "https://api.example.com/v1",
        apiKey = "sk-test",
        model = "test-model",
        updatedAt = 1L,
    )

    private fun spec(name: String, requiresApproval: Boolean = false) = ToolSpec(
        name = name,
        description = "tool $name",
        parametersSchema = JSONObject().put("type", "object").put("properties", JSONObject()),
        requiresApproval = requiresApproval,
    )

    @Test
    fun compositeAndFilteredExecutorsComposeWhitelistedToolsAndDispatchSafely() = runBlocking {
        val base = object : AgentToolExecutor {
            override val specs = listOf(spec("read"), spec("write"), spec("dup"))
            override suspend fun execute(call: ToolCall) = ToolExecutionResult("base:${call.name}")
        }
        val extra = object : AgentToolExecutor {
            override val specs = listOf(spec("dup"), spec("verify"))
            override suspend fun execute(call: ToolCall) = ToolExecutionResult("extra:${call.name}")
        }
        val filtered = FilteredToolExecutor(base, setOf("read", "dup"))
        val composite = CompositeToolExecutor(listOf(filtered, extra))

        assertEquals(listOf("read", "dup", "verify"), composite.specs.map { it.name })
        assertEquals("base:read", composite.execute(ToolCall("1", "read", "{}")).output)
        assertEquals("base:dup", composite.execute(ToolCall("2", "dup", "{}")).output)
        assertEquals("extra:verify", composite.execute(ToolCall("3", "verify", "{}")).output)

        val denied = filtered.execute(ToolCall("4", "write", "{}"))
        assertTrue(denied.isError)
        val unknown = composite.execute(ToolCall("5", "missing", "{}"))
        assertTrue(unknown.isError)
    }

    @Test
    fun sessionEngineSupportsCustomAgentApprovalGateEvictionAndImageCleanup() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val store = SessionImageStore(tempDir)
            var step = 0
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
                    step++
                    if (step == 1) {
                        onEvent(StreamEvent.ToolCallDelta(ToolCall("c1", "danger_op", "{}")))
                    } else {
                        onEvent(StreamEvent.TextDelta("done:$step"))
                    }
                    onEvent(StreamEvent.Finished("stop"))
                }
            }
            var executed = 0
            val executor = object : AgentToolExecutor {
                override val specs = listOf(spec("danger_op", requiresApproval = true))
                override suspend fun execute(call: ToolCall): ToolExecutionResult {
                    executed++
                    return ToolExecutionResult("ran")
                }
            }
            val engine = AgentSessionEngine<Unit, Unit>(
                namespace = "custom",
                scope = scope,
                profileProvider = { testProfile() },
                llmClient = transport,
                imageStore = store,
                bridgeFactory = { StubBridge(it) },
                initialSessionExtra = { Unit },
                initialTabExtra = { Unit },
            )

            engine.sendMessage("t1", "try op") { input ->
                AgentTurnPlan(
                    systemPrompt = "SYS",
                    toolExecutor = executor,
                    contextHeader = "",
                    currentUrl = input.bridge.tabUrl(),
                    approvalGate = ToolApprovalGate { _, _ -> ToolApprovalResult.Deny("blocked") },
                )
            }
            val tab1 = withTimeout(5_000L) {
                engine.tabStates.first { map ->
                    val s = map["t1"]?.activeSession
                    s != null && !s.running && s.messages.any { it is AgentMessage.Tool }
                }["t1"]!!
            }
            assertEquals(0, executed)
            val toolMsg = tab1.activeSession.messages.filterIsInstance<AgentMessage.Tool>().single()
            assertTrue(toolMsg.isError)
            assertEquals("blocked", toolMsg.output)

            val savedBySession = mutableListOf<Pair<String, File>>()
            repeat(AgentTabState.MAX_SESSIONS_PER_TAB) { idx ->
                val sid = engine.tabStates.value["t1"]!!.activeSessionId
                val img = store.saveBytesDirect(
                    sessionKey = engine.imageSessionKey(sid),
                    bytes = byteArrayOf(1, 2, 3),
                    mimeType = SessionImageStore.MIME_PNG,
                    width = 1,
                    height = 1,
                    source = AgentImageSource.UserUpload,
                )
                savedBySession.add(sid to File(img.filePath))
                engine.updateSession("t1", sid) {
                    it.copy(
                        messages = listOf(AgentMessage.User("u$idx", "msg $idx")),
                        updatedAt = 100L + idx,
                    )
                }
                engine.startNewSession("t1")
            }
            val afterEvict = assertNotNull(engine.tabStates.value["t1"])
            assertEquals(AgentTabState.MAX_SESSIONS_PER_TAB, afterEvict.sessions.size)
            assertFalse(savedBySession.first().second.exists())
            assertTrue(savedBySession.last().second.exists())

            engine.deleteSession("t1", savedBySession.last().first)
            assertFalse(savedBySession.last().second.exists())

            val activeSid = engine.tabStates.value["t1"]!!.activeSessionId
            val lastImg = store.saveBytesDirect(
                sessionKey = engine.imageSessionKey(activeSid),
                bytes = byteArrayOf(4, 5, 6),
                mimeType = SessionImageStore.MIME_PNG,
                width = 1,
                height = 1,
                source = AgentImageSource.PageScreenshot,
            )
            assertTrue(File(lastImg.filePath).isFile)
            engine.clearAll()
            assertFalse(File(lastImg.filePath).exists())
        } finally {
            scope.cancel()
        }
    }

    private class StubBridge(override val tabId: String) : WebPageBridge {
        override fun tabUrl(): String = "https://example.com"
        override fun tabTitle(): String = "Example"
        override fun consoleLogs(): List<ConsoleLogEntry> = emptyList()
        override fun networkEntries(): List<DevToolsNetworkEntry> = emptyList()
        override fun enabledPluginIds(): Set<String> = emptySet()
        override fun matchedUserscriptNames(url: String): List<String> = emptyList()
        override fun cookiesForUrl(url: String): List<Pair<String, String>> = emptyList()
        override suspend fun evaluateJs(script: String): String? = null
        override suspend fun evaluateAsync(code: String, timeoutMs: Long): String = """{"ok":true,"value":"ok"}"""
    }
}
