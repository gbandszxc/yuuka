package com.github.gbandszxc.yuuka.ai.userscript

import com.github.gbandszxc.yuuka.ai.AgentMessage
import com.github.gbandszxc.yuuka.ai.AiApiProtocol
import com.github.gbandszxc.yuuka.ai.AiProviderProfile
import com.github.gbandszxc.yuuka.ai.AiRequestOptions
import com.github.gbandszxc.yuuka.ai.AiStreamTransport
import com.github.gbandszxc.yuuka.ai.AiUsage
import com.github.gbandszxc.yuuka.ai.DevToolsAgentTools
import com.github.gbandszxc.yuuka.ai.DevToolsPageBridge
import com.github.gbandszxc.yuuka.ai.StreamEvent
import com.github.gbandszxc.yuuka.ai.ToolCall
import com.github.gbandszxc.yuuka.ai.ToolSpec
import com.github.gbandszxc.yuuka.browser.DevToolsNetworkEntry
import com.github.gbandszxc.yuuka.plugin.ConsoleLogEntry
import com.github.gbandszxc.yuuka.userscript.InstalledUserscript
import com.github.gbandszxc.yuuka.userscript.UserscriptMetadataParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

class AiUserscriptAgentTest {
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
    fun extractorHandlesThinkFencesValidationAndPreviewWrapper() {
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
        assertTrue(extracted.contains("document.querySelector('.promo')"))
        assertEquals("Removed the promotional banner safely.", UserscriptCodeExtractor.extractSummary(raw))

        val validated = UserscriptCodeExtractor.validate(extracted)
        assertTrue(validated.isSuccess)
        assertEquals("Banner Cleaner", validated.getOrThrow().name)

        val preview = UserscriptCodeExtractor.stripMetadataForPreview(extracted)
        assertFalse(preview.contains("==UserScript=="))
        assertTrue(preview.startsWith("(function() {"))
        assertTrue(preview.endsWith("})()"))

        val trailingCommentScript = "$sampleScript\n// end"
        val trailingPreview = UserscriptCodeExtractor.stripMetadataForPreview(trailingCommentScript)
        assertTrue(trailingPreview.endsWith("\n})()"))

        val rawWithoutFence = "Intro text\n$sampleScript"
        assertEquals(sampleScript, UserscriptCodeExtractor.extractSource(rawWithoutFence))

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
        val modelOutputWithWrongIdentity = """
            // ==UserScript==
            // @name         Renamed Banner Cleaner
            // @namespace    yuuka.ai
            // @version      1.0
            // @match        https://example.com/*
            // @grant        none
            // ==/UserScript==
            document.querySelectorAll('.new-promo').forEach(el => el.remove());
        """.trimIndent()

        val repaired = UserscriptCodeExtractor.ensureRepairIdentity(modelOutputWithWrongIdentity, existing)
        val repairedMeta = requireNotNull(UserscriptMetadataParser.parse(repaired))
        assertEquals(existing.name, repairedMeta.name)
        assertEquals(existing.namespace, repairedMeta.namespace)
        assertEquals(existing.id, repairedMeta.id)
        assertTrue(UserscriptMetadataParser.compareVersions(repairedMeta.version, existing.version) > 0)
        assertEquals("1.0.1", repairedMeta.version)

        val existingEmptyNs = requireNotNull(
            UserscriptMetadataParser.parse(
                """
                // ==UserScript==
                // @name         No NS Script
                // @version      2.1.3
                // ==/UserScript==
                console.log(1);
                """.trimIndent(),
            ),
        )
        val repairedEmptyNs = UserscriptCodeExtractor.ensureRepairIdentity(modelOutputWithWrongIdentity, existingEmptyNs)
        val repairedEmptyNsMeta = requireNotNull(UserscriptMetadataParser.parse(repairedEmptyNs))
        assertEquals(existingEmptyNs.id, repairedEmptyNsMeta.id)
        assertEquals("", repairedEmptyNsMeta.namespace)
        assertEquals("2.1.4", repairedEmptyNsMeta.version)
    }

    @Test
    fun readOnlyFilterExcludesAndRejectsDangerousTools() = runBlocking {
        val bridge = FakeBridge()
        val filter = ReadOnlyDevToolsToolExecutor(DevToolsAgentTools(bridge))
        val names = filter.specs.map { it.name }.toSet()

        assertEquals(setOf("get_page_state", "query_dom", "read_content"), names)
        assertFalse("eval_js" in names)
        assertFalse("read_storage" in names)

        val evalAttempt = filter.execute(ToolCall("t1", "eval_js", """{"code":"1+1","reason":"probe"}"""))
        assertTrue(evalAttempt.isError)
        assertEquals(0, bridge.evalAsyncCalls)

        val storageAttempt = filter.execute(ToolCall("t2", "read_storage", """{"kind":"local"}"""))
        assertTrue(storageAttempt.isError)
    }

    @Test
    fun multiStepInspectionProducesDraftAndSupportsPreviewAndInstall() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val bridge = FakeBridge()
            var callStep = 0
            var capturedToolNames: List<String> = emptyList()
            val previewedCodes = mutableListOf<String>()
            var installedSource: String? = null
            var installedReplacing: InstalledUserscript? = null
            var refreshCount = 0

            val existingMeta = requireNotNull(UserscriptMetadataParser.parse(sampleScript))
            val existingInstalled = InstalledUserscript(
                id = existingMeta.id,
                metadata = existingMeta,
                sourceCode = sampleScript,
                enabled = true,
                installedAt = 10L,
                updatedAt = 20L,
            )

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
                    capturedToolNames = tools.map { it.name }
                    callStep++
                    when (callStep) {
                        1 -> {
                            onEvent(StreamEvent.Usage(AiUsage(inputTokens = 120, outputTokens = 20)))
                            onEvent(
                                StreamEvent.ToolCallDelta(
                                    ToolCall("call_dom", "query_dom", """{"mode":"search","text":"promo"}"""),
                                ),
                            )
                            onEvent(StreamEvent.Finished("tool_calls"))
                        }
                        2 -> {
                            assertTrue(messages.any { it is AgentMessage.Tool && it.toolName == "query_dom" })
                            onEvent(StreamEvent.Usage(AiUsage(inputTokens = 180, outputTokens = 80)))
                            onEvent(
                                StreamEvent.TextDelta(
                                    """
                                    Updated selector for the new banner.
                                    ```javascript
                                    // ==UserScript==
                                    // @name         Different Name
                                    // @namespace    wrong.ns
                                    // @version      1.0
                                    // @match        https://example.com/*
                                    // ==/UserScript==
                                    document.querySelectorAll('.promo-v2').forEach(el => el.remove());
                                    ```
                                    """.trimIndent(),
                                ),
                            )
                            onEvent(StreamEvent.Finished("stop"))
                        }
                        else -> error("Unexpected step $callStep")
                    }
                }
            }

            val agent = AiUserscriptAgent(
                scope = scope,
                profileProvider = { testProfile() },
                llmClient = transport,
                bridgeFactory = { bridge },
                scriptLoader = { id -> existingInstalled.takeIf { it.id == id } },
                evalPreview = { _, code ->
                    previewedCodes.add(code)
                    """{"ok":true,"value":"removed 1"}"""
                },
                installer = { code, replacing ->
                    installedSource = code
                    installedReplacing = replacing
                    val meta = requireNotNull(UserscriptMetadataParser.parse(code))
                    Result.success(
                        existingInstalled.copy(
                            id = meta.id,
                            metadata = meta,
                            sourceCode = code,
                            updatedAt = 30L,
                        ),
                    )
                },
                onInstalledRefresh = { refreshCount++ },
            )

            agent.openForRepair("tab-1", existingInstalled.id)
            agent.setPrompt("tab-1", "Banner returned after site redesign")
            agent.generate("tab-1")

            val generated = withTimeout(5_000L) {
                agent.tabStates.first { map ->
                    val s = map["tab-1"]
                    s != null && !s.isRunning && (s.draft != null || s.error != null)
                }["tab-1"]!!
            }

            assertNull(generated.error)
            assertEquals(listOf("get_page_state", "query_dom", "read_content"), capturedToolNames)
            val draft = assertNotNull(generated.draft)
            assertEquals(existingMeta.id, draft.metadata.id)
            assertEquals(existingMeta.id, draft.replacingScriptId)
            assertEquals("1.0.1", draft.metadata.version)
            assertEquals("Updated selector for the new banner.", draft.summary)
            assertEquals(300, generated.usage?.inputTokens)
            assertEquals(100, generated.usage?.outputTokens)

            agent.previewOnPage("tab-1")
            val previewed = withTimeout(5_000L) {
                agent.tabStates.first { map -> map["tab-1"]?.previewed == true }["tab-1"]!!
            }
            assertEquals("removed 1", previewed.previewResult)
            assertEquals(1, previewedCodes.size)
            assertTrue(previewedCodes[0].startsWith("(function() {"))
            assertFalse(previewedCodes[0].contains("==UserScript=="))

            agent.installDraft("tab-1")
            val installed = withTimeout(5_000L) {
                agent.tabStates.first { map -> map["tab-1"]?.installedMessage != null }["tab-1"]!!
            }
            assertEquals("Banner Cleaner v1.0.1", installed.installedMessage)
            assertEquals(existingInstalled, installedReplacing)
            assertNotNull(installedSource)
            assertEquals(1, refreshCount)
        } finally {
            scope.cancel()
        }
    }

    private class FakeBridge : DevToolsPageBridge {
        override val tabId: String = "tab-1"
        var evalAsyncCalls: Int = 0

        override fun tabUrl(): String = "https://example.com/article"
        override fun tabTitle(): String = "Example Article"
        override fun consoleLogs(): List<ConsoleLogEntry> = emptyList()
        override fun networkEntries(): List<DevToolsNetworkEntry> = emptyList()
        override fun enabledPluginIds(): Set<String> = emptySet()
        override fun matchedUserscriptNames(url: String): List<String> = listOf("Banner Cleaner")
        override fun cookiesForUrl(url: String): List<Pair<String, String>> = emptyList()

        override suspend fun evaluateJs(script: String): String? =
            JSONObject.quote("""{"total":1,"items":[{"selector":".promo-v2","text":"Get app"}]}""")

        override suspend fun evaluateAsync(code: String, timeoutMs: Long): String {
            evalAsyncCalls++
            return """{"ok":true,"value":"ok"}"""
        }
    }
}
