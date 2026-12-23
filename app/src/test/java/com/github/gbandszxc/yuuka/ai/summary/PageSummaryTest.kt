package com.github.gbandszxc.yuuka.ai.summary

import com.github.gbandszxc.yuuka.ai.AgentMessage
import com.github.gbandszxc.yuuka.ai.AiApiProtocol
import com.github.gbandszxc.yuuka.ai.AiProviderProfile
import com.github.gbandszxc.yuuka.ai.AiRequestOptions
import com.github.gbandszxc.yuuka.ai.AiStreamTransport
import com.github.gbandszxc.yuuka.ai.AiUsage
import com.github.gbandszxc.yuuka.ai.StreamEvent
import com.github.gbandszxc.yuuka.ai.ToolSpec
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test

class PageSummaryTest {
    private val testProfile = AiProviderProfile(
        id = "p1",
        name = "Test",
        protocol = AiApiProtocol.OpenAiChat,
        baseUrl = "https://api.example.com/v1",
        apiKey = "sk-test",
        model = "test-model",
    )

    private fun fakeSnapshotJson(
        url: String = "https://example.com/post",
        title: String = "Example Article",
        commentCount: Int = 0,
        blocks: List<Triple<String, String, Boolean>> = listOf(
            Triple("s1", "First paragraph with enough details to summarize.", false),
            Triple("s2", "Second paragraph explaining trade-offs clearly.", false),
        ),
        truncated: Boolean = false,
    ): String {
        val arr = JSONArray()
        blocks.forEach { (id, text, isComment) ->
            arr.put(JSONObject().put("id", id).put("text", text).put("isComment", isComment))
        }
        val payload = JSONObject()
            .put("url", url)
            .put("title", title)
            .put("commentCount", commentCount)
            .put("blocks", arr)
            .put("truncated", truncated)
            .toString()
        return JSONObject.quote(payload)
    }

    @Test
    fun classifierDetectsDiscussionTermsAndArticle() {
        assertEquals(
            SummaryMode.Discussion,
            SummaryClassifier.classify(
                url = "https://github.com/org/repo/issues/42",
                title = "Crash on startup",
                commentBlockCount = 1,
                sampleText = "Steps to reproduce",
            ),
        )
        assertEquals(
            SummaryMode.Discussion,
            SummaryClassifier.classify(
                url = "https://www.reddit.com/r/androiddev/comments/abc123/compose_tips/",
                title = "Compose tips",
                commentBlockCount = 0,
                sampleText = "",
            ),
        )
        assertEquals(
            SummaryMode.Discussion,
            SummaryClassifier.classify(
                url = "https://blog.example.com/entry",
                title = "Release Notes",
                commentBlockCount = 4,
                sampleText = "Nice release",
            ),
        )
        assertEquals(
            SummaryMode.Terms,
            SummaryClassifier.classify(
                url = "https://example.com/privacy-policy",
                title = "Privacy",
                commentBlockCount = 0,
                sampleText = "",
            ),
        )
        assertEquals(
            SummaryMode.Terms,
            SummaryClassifier.classify(
                url = "https://example.com/legal/tos",
                title = "Acme",
                commentBlockCount = 0,
                sampleText = "",
            ),
        )
        assertEquals(
            SummaryMode.Article,
            SummaryClassifier.classify(
                url = "https://example.com/blog/how-tos-work",
                title = "Understanding Compose Layouts",
                commentBlockCount = 0,
                sampleText = "Layouts measure and place children in a single pass.",
            ),
        )
    }

    @Test
    fun citationParserDeduplicatesPreservesOrderAndFiltersInvalidIds() {
        val markdown = "Point A [#s3], repeated [#s3], alt [s1], invalid [#s99], upper [#S2]."
        val filtered = SummaryCitationParser.extractCitations(
            markdown = markdown,
            validAnchorIds = setOf("s1", "s2", "s3"),
        )
        assertEquals(
            listOf(
                SummaryCitation("s3", "#s3"),
                SummaryCitation("s1", "#s1"),
                SummaryCitation("s2", "#s2"),
            ),
            filtered,
        )

        val unfiltered = SummaryCitationParser.extractCitations(markdown)
        assertEquals(listOf("s3", "s1", "s99", "s2"), unfiltered.map { it.anchorId })
    }

    @Test
    fun summaryBudgetRespectsMaxCharsAndReportsTruncation() {
        val snapshot = PageSummarySnapshot(
            url = "https://example.com",
            title = "Long",
            detectedKind = SummaryMode.Article,
            blocks = listOf(
                SummaryBlock("s1", "A".repeat(40)),
                SummaryBlock("s2", "B".repeat(40)),
                SummaryBlock("s3", "C".repeat(40)),
            ),
            truncated = false,
        )
        val (formatted, truncated) = SummaryBudget.formatBlocks(snapshot, maxChars = 65)
        assertTrue(formatted.length <= 65)
        assertTrue(truncated)
        assertTrue(formatted.contains("[s1]"))
        assertFalse(formatted.contains("[s3]"))

        val (full, fullTruncated) = SummaryBudget.formatBlocks(snapshot, maxChars = 500)
        assertFalse(fullTruncated)
        assertTrue(full.contains("[s1]"))
        assertTrue(full.contains("[s2]"))
        assertTrue(full.contains("[s3]"))
    }

    @Test
    fun controllerStreamsSummaryFollowUpQaAndAccumulatesUsage() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val calls = mutableListOf<Pair<String, String>>()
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
                    calls += systemPrompt to (messages.single() as AgentMessage.User).text
                    if (calls.size == 1) {
                        onEvent(StreamEvent.TextDelta("## TL;DR\nSummary point [#s1] "))
                        onEvent(StreamEvent.TextDelta("and [#s2] [#s99]."))
                        onEvent(StreamEvent.Usage(AiUsage(inputTokens = 100, outputTokens = 40)))
                    } else {
                        onEvent(StreamEvent.TextDelta("Answer citing [#s2]."))
                        onEvent(StreamEvent.Usage(AiUsage(inputTokens = 50, outputTokens = 20)))
                    }
                }
            }
            var clock = 0L
            val controller = PageSummaryController(
                scope = scope,
                profileProvider = { testProfile },
                llmClient = transport,
                evalJs = { _, script ->
                    if (script.substringAfterLast("window.__yuukaSummary.").startsWith("extractSnapshot(")) fakeSnapshotJson() else "true"
                },
                languageTagProvider = { "zh-CN" },
                nowMs = { clock.also { clock += 60L } },
            )

            controller.summarize(tabId = "t1", mode = SummaryMode.Auto)
            val afterSummary = withTimeout(2_000) {
                controller.tabStates.first { map ->
                    val state = map["t1"]
                    state != null && !state.isStreaming && state.summaryMarkdown.isNotEmpty()
                }["t1"]
            }
            assertNotNull(afterSummary)
            assertNull(afterSummary.error)
            assertEquals(SummaryMode.Article, afterSummary.detectedKind)
            assertEquals("## TL;DR\nSummary point [#s1] and [#s2] [#s99].", afterSummary.summaryMarkdown)
            assertEquals(listOf("s1", "s2"), afterSummary.citations.map { it.anchorId })
            assertEquals(AiUsage(inputTokens = 100, outputTokens = 40), afterSummary.usage)
            assertTrue(calls[0].first.contains("Simplified Chinese"))

            controller.askFollowUp(tabId = "t1", question = "What are the trade-offs?")
            val afterQa = withTimeout(2_000) {
                controller.tabStates.first { map ->
                    val turn = map["t1"]?.qaTurns?.firstOrNull()
                    turn != null && !turn.isStreaming && turn.answer.isNotEmpty()
                }["t1"]
            }
            assertNotNull(afterQa)
            assertEquals(1, afterQa.qaTurns.size)
            val turn = afterQa.qaTurns.single()
            assertNull(turn.error)
            assertEquals("Answer citing [#s2].", turn.answer)
            assertEquals(listOf("s2"), turn.citations.map { it.anchorId })
            assertEquals(AiUsage(inputTokens = 150, outputTokens = 60), afterQa.usage)
            assertTrue(calls[1].second.contains("What are the trade-offs?"))
            assertTrue(controller.jumpToCitation("t1", "s2"))
            assertFalse(controller.jumpToCitation("t1", "bad-id"))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun controllerCancelStopsActiveSummaryStream() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val started = CompletableDeferred<Unit>()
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
                    onEvent(StreamEvent.TextDelta("Partial [#s1]"))
                    started.complete(Unit)
                    awaitCancellation()
                }
            }
            var clock = 100L
            val controller = PageSummaryController(
                scope = scope,
                profileProvider = { testProfile },
                llmClient = transport,
                evalJs = { _, _ -> fakeSnapshotJson() },
                languageTagProvider = { "en-US" },
                nowMs = { clock.also { clock += 60L } },
            )

            controller.summarize(tabId = "t1")
            withTimeout(2_000) { started.await() }
            assertTrue(controller.tabStates.value["t1"]?.isStreaming == true)

            controller.cancel("t1")
            val settled = withTimeout(2_000) {
                controller.tabStates.first { map ->
                    map["t1"]?.isStreaming == false
                }["t1"]
            }
            assertNotNull(settled)
            assertEquals("Partial [#s1]", settled.summaryMarkdown)
        } finally {
            scope.cancel()
        }
    }
}
