package com.github.gbandszxc.yuuka.ai.userscript

import com.github.gbandszxc.yuuka.ai.AgentImageSource
import com.github.gbandszxc.yuuka.ai.AgentMessage
import com.github.gbandszxc.yuuka.ai.AiApiProtocol
import com.github.gbandszxc.yuuka.ai.AiProviderProfile
import com.github.gbandszxc.yuuka.ai.AiRequestOptions
import com.github.gbandszxc.yuuka.ai.AiStreamTransport
import com.github.gbandszxc.yuuka.ai.AiUsage
import com.github.gbandszxc.yuuka.ai.DevToolsPageBridge
import com.github.gbandszxc.yuuka.ai.SessionImageStore
import com.github.gbandszxc.yuuka.ai.StreamEvent
import com.github.gbandszxc.yuuka.ai.ToolCall
import com.github.gbandszxc.yuuka.ai.ToolSpec
import com.github.gbandszxc.yuuka.browser.DevToolsNetworkEntry
import com.github.gbandszxc.yuuka.plugin.ConsoleLogEntry
import com.github.gbandszxc.yuuka.userscript.InstalledUserscript
import com.github.gbandszxc.yuuka.userscript.UserscriptMetadata
import com.github.gbandszxc.yuuka.userscript.UserscriptMetadataParser
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

class AiUserscriptAgentTest {
    private val tempDir: File = Files.createTempDirectory("yuuka-us-agent-").toFile()

    @AfterTest
    fun cleanup() {
        tempDir.deleteRecursively()
    }

    private val sampleScript = """
        // ==UserScript==
        // @name         Banner Cleaner
        // @namespace    example.ns
        // @version      1.0
        // @match        https://example.com/*
        // @grant        none
        // ==/UserScript==
        const banner = document.querySelector('.promo');
        if (banner) banner.remove();
    """.trimIndent()

    private fun testProfile(): AiProviderProfile = AiProviderProfile(
        id = "p1",
        presetId = "custom",
        name = "Test",
        protocol = AiApiProtocol.OpenAiChat,
        baseUrl = "https://api.example.com/v1",
        apiKey = "sk-test",
        model = "test-model",
        updatedAt = 1L,
    )

    @Test
    fun extractorHandlesThinkFencesValidationAndBodyExtraction() {
        val raw = """
            <think>I should query .promo first.</think>
            Removed the promotional banner safely.
            ```javascript
            $sampleScript
            ```
        """.trimIndent()

        val extracted = UserscriptCodeExtractor.extractSource(raw)
        assertNotNull(extracted)
        assertTrue(extracted.startsWith("// ==UserScript=="))
        assertEquals("Removed the promotional banner safely.", UserscriptCodeExtractor.extractSummary(raw))

        val body = UserscriptCodeExtractor.extractBodyForPreview(extracted)
        assertFalse(body.contains("==UserScript=="))
        assertTrue(body.contains("document.querySelector('.promo')"))

        val preview = UserscriptCodeExtractor.stripMetadataForPreview(extracted)
        assertTrue(preview.startsWith("(function() {"))
        assertTrue(preview.endsWith("})()"))

        val emptyBody = """
            // ==UserScript==
            // @name         Empty
            // @namespace    yuuka.ai
            // @version      1.0.0
            // ==/UserScript==
            // only comment
        """.trimIndent()
        assertTrue(UserscriptCodeExtractor.validate(emptyBody).isFailure)
        assertTrue(UserscriptCodeExtractor.validate("console.log('no header');").isFailure)
        assertNull(UserscriptCodeExtractor.extractSource("no script block here"))
    }

    @Test
    fun bumpPatchVersionAndEnsureRepairIdentityPreserveIdAndBumpVersion() {
        assertEquals("1.0.1", UserscriptCodeExtractor.bumpPatchVersion("1.0"))
        assertEquals("1.2.4", UserscriptCodeExtractor.bumpPatchVersion("1.2.3"))
        assertEquals("2.0.1", UserscriptCodeExtractor.bumpPatchVersion("2"))
        assertEquals("1.0.1", UserscriptCodeExtractor.bumpPatchVersion("invalid"))
        assertEquals("1.2.4", UserscriptCodeExtractor.bumpPatchVersion("1.2.3-rc1"))

        val existing = requireNotNull(UserscriptMetadataParser.parse(sampleScript))
        val wrongIdentity = """
            // ==UserScript==
            // @name         Renamed Banner Cleaner
            // @namespace    yuuka.ai
            // @version      1.0
            // @match        https://example.com/*
            // @grant        none
            // ==/UserScript==
            document.querySelectorAll('.new-promo').forEach(el => el.remove());
        """.trimIndent()
        val repaired = UserscriptCodeExtractor.ensureRepairIdentity(wrongIdentity, existing)
        val repairedMeta = requireNotNull(UserscriptMetadataParser.parse(repaired))
        assertEquals(existing.id, repairedMeta.id)
        assertEquals("1.0.1", repairedMeta.version)
    }

    @Test
    fun clarificationReplyWithoutCodeSucceedsWithoutError() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val bridge = FakeBridge()
            val store = SessionImageStore(tempDir)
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
                    onEvent(StreamEvent.TextDelta("Which logo should be hidden: header icon or footer mark?"))
                    onEvent(StreamEvent.Finished("stop"))
                }
            }
            val agent = AiUserscriptAgent(
                scope = scope,
                profileProvider = { testProfile() },
                llmClient = transport,
                imageStore = store,
                bridgeFactory = { bridge },
                scriptLoader = { null },
                installer = { _, _ -> Result.failure(IllegalStateException("unused")) },
            )

            agent.sendMessage("tab-1", "Hide the logo")
            val state = withTimeout(5_000L) {
                agent.tabStates.first { map ->
                    val s = map["tab-1"]?.activeSession
                    s != null && !s.running && s.messages.any { it is AgentMessage.Assistant }
                }["tab-1"]!!
            }
            val assistant = state.activeSession.messages.filterIsInstance<AgentMessage.Assistant>().single()
            assertNull(assistant.error)
            assertTrue(assistant.text.contains("Which logo"))
            assertNull(state.activeSession.draft)
            assertEquals(0, bridge.revertCalls)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun selfVerifyLoopFixesErrorAutoRevertsAndSupportsUserPreviewAndRepair() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val bridge = FakeBridge()
            val store = SessionImageStore(tempDir)
            val existingMeta = requireNotNull(UserscriptMetadataParser.parse(sampleScript))
            val existingInstalled = InstalledUserscript(
                id = existingMeta.id,
                metadata = existingMeta,
                sourceCode = sampleScript,
                enabled = true,
                installedAt = 1L,
                updatedAt = 2L,
            )

            var previewRunCount = 0
            bridge.previewHandler = { _, _, _ ->
                previewRunCount++
                if (previewRunCount == 1) {
                    """{"ok":false,"runtimeMs":3,"domMutations":0,"consoleErrors":[],"error":"TypeError: null"}"""
                } else {
                    """{"ok":true,"runtimeMs":4,"domMutations":1,"addedStyles":1,"consoleErrors":[],"verifyResult":{"hidden":true},"error":null}"""
                }
            }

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
                    val toolNames = tools.map { it.name }
                    assertTrue("test_userscript" in toolNames)
                    assertTrue("revert_userscript_preview" in toolNames)
                    assertFalse("eval_js" in toolNames)
                    when (step) {
                        1 -> {
                            val args = JSONObject()
                                .put("source_code", sampleScript)
                                .put("verify_js", "document.querySelector('.promo') === null")
                                .put("summary", "Hide promo v1")
                            onEvent(StreamEvent.ToolCallDelta(ToolCall("c1", "test_userscript", args.toString())))
                        }
                        2 -> {
                            val fixedScript = """
                                // ==UserScript==
                                // @name         Different Name
                                // @namespace    wrong.ns
                                // @version      1.0
                                // @match        https://example.com/*
                                // ==/UserScript==
                                document.querySelectorAll('.promo-v2').forEach(el => el.remove());
                            """.trimIndent()
                            val args = JSONObject()
                                .put("source_code", fixedScript)
                                .put("verify_js", "{ hidden: !document.querySelector('.promo-v2') }")
                                .put("summary", "Hide redesigned promo")
                            onEvent(StreamEvent.Usage(AiUsage(100, 40)))
                            onEvent(StreamEvent.ToolCallDelta(ToolCall("c2", "test_userscript", args.toString())))
                        }
                        else -> {
                            onEvent(StreamEvent.TextDelta("Verified. Tap Preview to inspect."))
                        }
                    }
                    onEvent(StreamEvent.Finished("stop"))
                }
            }

            var installedReplacing: InstalledUserscript? = null
            val agent = AiUserscriptAgent(
                scope = scope,
                profileProvider = { testProfile() },
                llmClient = transport,
                imageStore = store,
                bridgeFactory = { bridge },
                scriptLoader = { id -> existingInstalled.takeIf { it.id == id } },
                installer = { code, replacing ->
                    installedReplacing = replacing
                    val meta = requireNotNull(UserscriptMetadataParser.parse(code))
                    Result.success(existingInstalled.copy(id = meta.id, metadata = meta, sourceCode = code))
                },
                mainDispatcher = Dispatchers.Unconfined,
            )

            agent.openForRepair("tab-1", existingInstalled.id)
            agent.sendMessage("tab-1", "Promo came back")

            val afterTurn = withTimeout(5_000L) {
                agent.tabStates.first { map ->
                    val tab = map["tab-1"]
                    tab != null && !tab.activeSession.running && tab.activeSession.draft?.verified == true
                }["tab-1"]!!
            }

            assertEquals(1, bridge.revertCalls)
            assertFalse(afterTurn.previewActive)
            val draft = assertNotNull(afterTurn.activeSession.draft)
            assertEquals(existingMeta.id, draft.metadata.id)
            assertEquals("1.0.1", draft.metadata.version)
            assertTrue(draft.verified)
            assertTrue(draft.verifyReport.orEmpty().contains("DOM 1"))

            val collapsedCalled = CompletableDeferred<Unit>()
            agent.startUserPreview("tab-1") { collapsedCalled.complete(Unit) }
            val previewing = withTimeout(5_000L) {
                agent.tabStates.first { map -> map["tab-1"]?.previewActive == true }["tab-1"]!!
            }
            withTimeout(5_000L) { collapsedCalled.await() }
            assertTrue(collapsedCalled.isCompleted)
            assertNull(previewing.previewError)
            assertEquals("Banner Cleaner", previewing.previewScriptName)

            agent.onTabPageStarted("tab-1", "https://example.com/article")
            val afterReload = withTimeout(5_000L) {
                agent.tabStates.first { map -> map["tab-1"]?.previewActive == false }["tab-1"]!!
            }
            assertFalse(afterReload.previewActive)

            agent.startUserPreview("tab-1")
            withTimeout(5_000L) { agent.tabStates.first { it["tab-1"]?.previewActive == true } }
            agent.revertUserPreview("tab-1")
            val afterRevert = withTimeout(5_000L) {
                agent.tabStates.first { it["tab-1"]?.previewActive == false }["tab-1"]!!
            }
            assertFalse(afterRevert.previewActive)

            bridge.previewHandler = { _, _, _ -> """{"ok":false,"error":""}""" }
            agent.startUserPreview("tab-1")
            val errorState = withTimeout(5_000L) {
                agent.tabStates.first { it["tab-1"]?.previewError != null }["tab-1"]!!
            }
            assertEquals("Preview failed", errorState.previewError)
            assertFalse(errorState.previewActive)

            agent.installDraft("tab-1")
            val installed = withTimeout(5_000L) {
                agent.tabStates.first { it["tab-1"]?.activeSession?.draft?.installedVersionLabel != null }["tab-1"]!!
            }
            assertEquals(existingInstalled, installedReplacing)
            assertEquals("Banner Cleaner v1.0.1", installed.activeSession.draft?.installedVersionLabel)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun sessionDeletionTabCloseAndClearAllCleanTempImages() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val bridge = FakeBridge()
            val store = SessionImageStore(tempDir)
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
                    onEvent(StreamEvent.TextDelta("ok"))
                    onEvent(StreamEvent.Finished("stop"))
                }
            }
            val agent = AiUserscriptAgent(
                scope = scope,
                profileProvider = { testProfile() },
                llmClient = transport,
                imageStore = store,
                bridgeFactory = { bridge },
                scriptLoader = { null },
                installer = { _, _ -> Result.failure(IllegalStateException("unused")) },
            )

            agent.sendMessage("t1", "first")
            val s1 = withTimeout(5_000L) {
                agent.tabStates.first { it["t1"]?.activeSession?.running == false && it["t1"]!!.activeSession.messages.isNotEmpty() }["t1"]!!
                    .activeSessionId
            }
            val img1 = store.saveBytesDirect(
                sessionKey = "us_$s1",
                bytes = byteArrayOf(1, 2, 3),
                mimeType = SessionImageStore.MIME_PNG,
                width = 2,
                height = 2,
                source = AgentImageSource.PageScreenshot,
            )
            assertTrue(File(img1.filePath).isFile)

            agent.deleteSession("t1", s1)
            assertFalse(File(img1.filePath).exists())

            agent.sendMessage("t2", "second")
            val s2 = withTimeout(5_000L) {
                agent.tabStates.first { it["t2"]?.activeSession?.running == false && it["t2"]!!.activeSession.messages.isNotEmpty() }["t2"]!!
                    .activeSessionId
            }
            val img2 = store.saveBytesDirect(
                sessionKey = "us_$s2",
                bytes = byteArrayOf(4, 5, 6),
                mimeType = SessionImageStore.MIME_PNG,
                width = 2,
                height = 2,
                source = AgentImageSource.UserUpload,
            )
            assertTrue(File(img2.filePath).isFile)
            agent.removeTabs(setOf("t2"))
            assertFalse(File(img2.filePath).exists())

            agent.sendMessage("t3", "third")
            val s3 = withTimeout(5_000L) {
                agent.tabStates.first { it["t3"]?.activeSession?.running == false && it["t3"]!!.activeSession.messages.isNotEmpty() }["t3"]!!
                    .activeSessionId
            }
            val img3 = store.saveBytesDirect(
                sessionKey = "us_$s3",
                bytes = byteArrayOf(7, 8, 9),
                mimeType = SessionImageStore.MIME_PNG,
                width = 2,
                height = 2,
                source = AgentImageSource.PageImage,
            )
            assertTrue(File(img3.filePath).isFile)
            agent.clearAll()
            assertFalse(File(img3.filePath).exists())
        } finally {
            scope.cancel()
        }
    }

    private class FakeBridge : DevToolsPageBridge {
        override val tabId: String = "tab-1"
        var revertCalls: Int = 0
        var previewHandler: (UserscriptMetadata, String, String?) -> String = { _, _, _ ->
            """{"ok":true,"runtimeMs":2,"domMutations":1,"addedStyles":0,"consoleErrors":[],"verifyResult":true,"error":null}"""
        }

        override fun tabUrl(): String = "https://example.com/article"
        override fun tabTitle(): String = "Example Article"
        override fun consoleLogs(): List<ConsoleLogEntry> = emptyList()
        override fun networkEntries(): List<DevToolsNetworkEntry> = emptyList()
        override fun enabledPluginIds(): Set<String> = emptySet()
        override fun matchedUserscriptNames(url: String): List<String> = listOf("Banner Cleaner")
        override fun cookiesForUrl(url: String): List<Pair<String, String>> = emptyList()
        override suspend fun evaluateJs(script: String): String? =
            JSONObject.quote("""{"total":1,"items":[{"selector":".promo-v2","text":"Get app"}]}""")
        override suspend fun evaluateAsync(code: String, timeoutMs: Long): String =
            """{"ok":true,"value":"ok"}"""
        override suspend fun runUserscriptPreview(
            metadata: UserscriptMetadata,
            sourceCode: String,
            verifyJs: String?,
            timeoutMs: Long,
        ): String = previewHandler(metadata, sourceCode, verifyJs)

        override suspend fun revertUserscriptPreview(): String {
            revertCalls++
            return """{"reverted":true}"""
        }
    }
}
