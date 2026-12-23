package com.github.gbandszxc.yuuka.ai.translate

import com.github.gbandszxc.yuuka.ai.AgentMessage
import com.github.gbandszxc.yuuka.ai.AiApiProtocol
import com.github.gbandszxc.yuuka.ai.AiModelRole
import com.github.gbandszxc.yuuka.ai.AiProviderProfile
import com.github.gbandszxc.yuuka.ai.AiRequestOptions
import com.github.gbandszxc.yuuka.ai.AiStreamTransport
import com.github.gbandszxc.yuuka.ai.AiUsage
import com.github.gbandszxc.yuuka.ai.StreamEvent
import com.github.gbandszxc.yuuka.ai.ToolSpec
import com.github.gbandszxc.yuuka.data.db.TranslationCacheEntity
import com.github.gbandszxc.yuuka.data.db.TranslationGlossaryEntity
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class PageTranslateTest {
    private val testProfile = AiProviderProfile(
        id = "p-fast",
        presetId = "custom",
        name = "Fast",
        protocol = AiApiProtocol.OpenAiChat,
        baseUrl = "https://api.example.com/v1",
        apiKey = "sk-test",
        model = "model-a",
        updatedAt = 1L,
    )

    private class FakeTransport(
        private val responder: suspend (sessionId: String, userPrompt: String) -> Pair<String, AiUsage?>,
    ) : AiStreamTransport {
        val calls = mutableListOf<Pair<String, String>>()

        override suspend fun stream(
            profile: AiProviderProfile,
            sessionId: String,
            systemPrompt: String,
            tools: List<ToolSpec>,
            messages: List<AgentMessage>,
            options: AiRequestOptions,
            onEvent: suspend (StreamEvent) -> Unit,
        ) {
            val userText = (messages.lastOrNull() as? AgentMessage.User)?.text.orEmpty()
            synchronized(calls) { calls.add(sessionId to userText) }
            val (reply, usage) = responder(sessionId, userText)
            onEvent(StreamEvent.TextDelta(reply))
            if (usage != null) onEvent(StreamEvent.Usage(usage))
            onEvent(StreamEvent.Finished("stop"))
        }
    }

    private suspend fun awaitUntil(timeoutMs: Long = 2000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            delay(10L)
        }
        assertTrue(predicate(), "Timed out waiting for condition")
    }

    @Test
    fun parseBriefJsonGivesUserGlossaryCaseInsensitivePrecedence() {
        val raw = """
            <think>analyzing page</think>
            ```json
            {
              "detectedLang": "en",
              "domainTone": "technical",
              "glossary": {
                "Kernel": "内核",
                "Millennium": "千禧年"
              },
              "keepOriginal": ["Yuuka", "API", "Yuuka"]
            }
            ```
        """.trimIndent()
        val brief = PageTranslateCodec.parseBriefJson(
            raw = raw,
            userGlossary = mapOf("kernel" to "核心", "Halo" to "光环"),
        )
        assertEquals("en", brief.detectedLang)
        assertEquals("technical", brief.domainTone)
        assertEquals("千禧年", brief.glossary["Millennium"])
        assertEquals("核心", brief.glossary["kernel"])
        assertEquals(null, brief.glossary["Kernel"])
        assertEquals("光环", brief.glossary["Halo"])
        assertEquals(listOf("Yuuka", "API"), brief.keepOriginal)
    }

    @Test
    fun cacheKeyIsDeterministicAndSensitiveToInputs() {
        val fpA = PageTranslateCodec.glossaryFingerprint(mapOf("b" to "2", "a" to "1"))
        val fpAReordered = PageTranslateCodec.glossaryFingerprint(mapOf("a" to "1", "b" to "2"))
        val fpB = PageTranslateCodec.glossaryFingerprint(mapOf("a" to "1", "b" to "3"))
        assertEquals(fpA, fpAReordered)
        assertNotEquals(fpA, fpB)

        val base = PageTranslateCodec.cacheKey("Hello world", "zh-CN", "model-a", fpA)
        val same = PageTranslateCodec.cacheKey("Hello world", "zh-CN", "model-a", fpAReordered)
        val diffLang = PageTranslateCodec.cacheKey("Hello world", "ja", "model-a", fpA)
        val diffModel = PageTranslateCodec.cacheKey("Hello world", "zh-CN", "model-b", fpA)
        val diffGlossary = PageTranslateCodec.cacheKey("Hello world", "zh-CN", "model-a", fpB)

        assertEquals(base, same)
        assertNotEquals(base, diffLang)
        assertNotEquals(base, diffModel)
        assertNotEquals(base, diffGlossary)
    }

    @Test
    fun parsePass2ItemsSupportsItemsArrayMapRawArrayAndFiltersUnknownIds() {
        val expected = setOf("t1", "t2")

        val fromItems = PageTranslateCodec.parsePass2Items(
            """{"items":[{"id":"t1","text":"一"},{"id":"t2","text":"二"},{"id":"t9","text":"ignore"}]}""",
            expected,
        )
        assertEquals(mapOf("t1" to "一", "t2" to "二"), fromItems)

        val fromTranslations = PageTranslateCodec.parsePass2Items(
            """{"translations":{"t1":"甲","t2":"乙","extra":"丙"}}""",
            expected,
        )
        assertEquals(mapOf("t1" to "甲", "t2" to "乙"), fromTranslations)

        val fromRawArray = PageTranslateCodec.parsePass2Items(
            """[{"id":"t2","text":"二"},{"id":"t1","text":"一"},{"id":"x","text":"bad"}]""",
            expected,
        )
        assertEquals(mapOf("t2" to "二", "t1" to "一"), fromRawArray)
    }

    @Test
    fun sanitizeInlinePlaceholderResultStripsUnknownTagsAndBalancesPlaceholders() {
        val cleaned = PageTranslateCodec.sanitizeInlinePlaceholderResult(
            translated = """<b>你好</b> <t0>点击 <t1>这里</t1></t0> <script>alert(1)</script> <t99>bad</t99> <t0 onclick="x">attr</t0> <t1>unclosed""",
            allowedTagCount = 2,
        )
        assertEquals("你好 <t0>点击 <t1>这里</t1></t0> alert(1) bad attr unclosed", cleaned)

        val noTagsAllowed = PageTranslateCodec.sanitizeInlinePlaceholderResult(
            translated = "<t0>text</t0> <em>ok</em>",
            allowedTagCount = 0,
        )
        assertEquals("text ok", noTagsAllowed)

        val crossed = PageTranslateCodec.sanitizeInlinePlaceholderResult(
            translated = "<t0>a <t1>b</t0> c</t1>",
            allowedTagCount = 2,
        )
        assertEquals("<t0>a b</t0> c", crossed)
    }

    @Test
    fun controllerRunsPass1ThenPass2AndWritesCacheForRegularTab() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val applied = mutableListOf<String>()
            val cache = mutableMapOf<String, TranslationCacheEntity>()
            var batchDrained = false

            val transport = FakeTransport { sessionId, _ ->
                if (sessionId.startsWith("tr-p1-")) {
                    """{"detectedLang":"en","domainTone":"neutral","glossary":{"Yuuka":"优香"},"keepOriginal":[]}""" to
                        AiUsage(inputTokens = 100, outputTokens = 20)
                } else {
                    """{"items":[{"id":"t1","text":"你好 <t0>优香</t0>"}]}""" to
                        AiUsage(inputTokens = 50, outputTokens = 15)
                }
            }

            val controller = PageTranslateController(
                scope = scope,
                profileForRole = { testProfile },
                llmClient = transport,
                evalJs = { _, script ->
                    val tail = script.substringAfterLast("window.__yuukaTranslate.")
                    when {
                        tail.startsWith("collectPass1Sample(") -> JSONObject.quote("""{"url":"https://example.com","title":"Demo","lang":"en","headings":[],"samples":["Hello Yuuka"]}""")
                        tail.startsWith("scanBlocks(") -> JSONObject.quote("""{"total":1,"translated":0,"remaining":1}""")
                        tail.startsWith("drainPriorityBatch(") -> {
                            if (!batchDrained) {
                                batchDrained = true
                                JSONObject.quote(
                                    JSONObject()
                                        .put("total", 1)
                                        .put("translated", 0)
                                        .put("remaining", 0)
                                        .put(
                                            "items",
                                            JSONArray().put(
                                                JSONObject()
                                                    .put("id", "t1")
                                                    .put("text", "Hello <t0>Yuuka</t0>")
                                                    .put("hash", "abc")
                                                    .put("tagCount", 1),
                                            ),
                                        )
                                        .toString(),
                                )
                            } else {
                                JSONObject.quote("""{"total":1,"translated":1,"remaining":0,"items":[]}""")
                            }
                        }
                        tail.startsWith("applyTranslations(") -> {
                            applied.add(script)
                            JSONObject.quote("""{"applied":1,"total":1,"translated":1,"remaining":0}""")
                        }
                        else -> JSONObject.quote("ok")
                    }
                },
                isIncognitoProvider = { false },
                tabUrlProvider = { "https://www.example.com/post" },
                cacheGet = { keys -> keys.mapNotNull { cache[it] }.associateBy { it.cacheKey } },
                cachePut = { entries -> entries.forEach { cache[it.cacheKey] = it } },
                glossaryGet = { emptyList() },
                glossaryUpsert = { _, _, _ -> },
                glossaryDelete = { },
                pollIntervalMs = 20L,
            )

            controller.startOrResume("tab-1")
            awaitUntil { controller.tabStates.value["tab-1"]?.phase == TranslatePhase.Ready }

            val state = controller.tabStates.value.getValue("tab-1")
            assertEquals("example.com", state.host)
            assertEquals(1, state.translatedCount)
            assertEquals(1, state.totalCount)
            assertEquals(150, state.usage?.inputTokens)
            assertEquals(35, state.usage?.outputTokens)
            assertEquals(1, applied.size)
            assertEquals(1, cache.size)
            assertEquals(1, transport.calls.count { it.first.startsWith("tr-p1-") })
            assertEquals(1, transport.calls.count { it.first.startsWith("tr-p2-") })
            controller.clearAll()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun controllerCacheHitSkipsPass2LlmCallAndIncognitoSkipsCachePut() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val userGlossary = listOf(
                TranslationGlossaryEntity(
                    id = "g1",
                    domain = "example.com",
                    sourceTerm = "Yuuka",
                    targetTerm = "优香",
                    updatedAt = 1L,
                ),
            )
            val glossaryFp = PageTranslateCodec.glossaryFingerprint(mapOf("Yuuka" to "优香"))
            val cachedKey = PageTranslateCodec.cacheKey("Hello world", "zh-CN", testProfile.model, glossaryFp)
            val cachedEntity = TranslationCacheEntity(
                cacheKey = cachedKey,
                sourceLang = "en",
                targetLang = "zh-CN",
                translatedText = "你好世界",
                updatedAt = 1L,
                lastAccessedAt = 1L,
            )
            val cacheWrites = AtomicInteger(0)
            var hitDrained = false

            val hitTransport = FakeTransport { sessionId, _ ->
                if (sessionId.startsWith("tr-p1-")) {
                    """{"detectedLang":"en","domainTone":"casual","glossary":{},"keepOriginal":[]}""" to AiUsage(inputTokens = 10)
                } else {
                    error("Pass 2 LLM must be skipped on cache hit")
                }
            }
            val hitController = PageTranslateController(
                scope = scope,
                profileForRole = { role -> if (role == AiModelRole.Fast) testProfile else testProfile },
                llmClient = hitTransport,
                evalJs = { _, script ->
                    val tail = script.substringAfterLast("window.__yuukaTranslate.")
                    when {
                        tail.startsWith("collectPass1Sample(") -> JSONObject.quote("""{"url":"https://example.com","title":"T","lang":"en","headings":[],"samples":["Hello world"]}""")
                        tail.startsWith("scanBlocks(") -> JSONObject.quote("""{"total":1,"translated":0,"remaining":1}""")
                        tail.startsWith("drainPriorityBatch(") -> {
                            if (!hitDrained) {
                                hitDrained = true
                                JSONObject.quote("""{"total":1,"translated":0,"remaining":0,"items":[{"id":"t1","text":"Hello world","hash":"h1","tagCount":0}]}""")
                            } else {
                                JSONObject.quote("""{"total":1,"translated":1,"remaining":0,"items":[]}""")
                            }
                        }
                        tail.startsWith("applyTranslations(") -> JSONObject.quote("""{"applied":1,"total":1,"translated":1,"remaining":0}""")
                        else -> JSONObject.quote("ok")
                    }
                },
                isIncognitoProvider = { false },
                tabUrlProvider = { "https://example.com" },
                cacheGet = { keys -> keys.filter { it == cachedKey }.associateWith { cachedEntity } },
                cachePut = { cacheWrites.addAndGet(it.size) },
                glossaryGet = { userGlossary },
                glossaryUpsert = { _, _, _ -> },
                glossaryDelete = { },
                pollIntervalMs = 20L,
            )

            hitController.startOrResume("tab-hit")
            awaitUntil { hitController.tabStates.value["tab-hit"]?.phase == TranslatePhase.Ready }
            assertEquals(0, hitTransport.calls.count { it.first.startsWith("tr-p2-") })
            assertEquals(0, cacheWrites.get())
            hitController.clearAll()

            var incDrained = false
            val incTransport = FakeTransport { sessionId, _ ->
                if (sessionId.startsWith("tr-p1-")) {
                    """{"detectedLang":"en","domainTone":"casual","glossary":{},"keepOriginal":[]}""" to null
                } else {
                    """{"items":[{"id":"t1","text":"秘密译文"}]}""" to null
                }
            }
            val incController = PageTranslateController(
                scope = scope,
                profileForRole = { testProfile },
                llmClient = incTransport,
                evalJs = { _, script ->
                    val tail = script.substringAfterLast("window.__yuukaTranslate.")
                    when {
                        tail.startsWith("collectPass1Sample(") -> JSONObject.quote("""{"url":"https://example.com","title":"T","lang":"en","headings":[],"samples":["Secret text"]}""")
                        tail.startsWith("scanBlocks(") -> JSONObject.quote("""{"total":1,"translated":0,"remaining":1}""")
                        tail.startsWith("drainPriorityBatch(") -> {
                            if (!incDrained) {
                                incDrained = true
                                JSONObject.quote("""{"total":1,"translated":0,"remaining":0,"items":[{"id":"t1","text":"Secret text","hash":"h2","tagCount":0}]}""")
                            } else {
                                JSONObject.quote("""{"total":1,"translated":1,"remaining":0,"items":[]}""")
                            }
                        }
                        tail.startsWith("applyTranslations(") -> JSONObject.quote("""{"applied":1,"total":1,"translated":1,"remaining":0}""")
                        else -> JSONObject.quote("ok")
                    }
                },
                isIncognitoProvider = { true },
                tabUrlProvider = { "https://example.com" },
                cacheGet = { emptyMap() },
                cachePut = { cacheWrites.addAndGet(it.size) },
                glossaryGet = { emptyList() },
                glossaryUpsert = { _, _, _ -> },
                glossaryDelete = { },
                pollIntervalMs = 20L,
            )

            incController.startOrResume("tab-inc")
            awaitUntil { incController.tabStates.value["tab-inc"]?.phase == TranslatePhase.Ready }
            assertEquals(1, incTransport.calls.count { it.first.startsWith("tr-p2-") })
            assertEquals(0, cacheWrites.get())
            incController.clearAll()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun controllerCancellationStopsPollingAndPreventsFurtherCalls() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val pass2Started = CompletableDeferred<Unit>()
            val pollCount = AtomicInteger(0)
            val transport = FakeTransport { sessionId, _ ->
                if (sessionId.startsWith("tr-p1-")) {
                    """{"detectedLang":"en","domainTone":"neutral","glossary":{},"keepOriginal":[]}""" to null
                } else {
                    pass2Started.complete(Unit)
                    delay(5_000L)
                    """{"items":[{"id":"t1","text":"never"}]}""" to null
                }
            }
            val controller = PageTranslateController(
                scope = scope,
                profileForRole = { testProfile },
                llmClient = transport,
                evalJs = { _, script ->
                    val tail = script.substringAfterLast("window.__yuukaTranslate.")
                    when {
                        tail.startsWith("collectPass1Sample(") -> JSONObject.quote("""{"url":"https://example.com","title":"T","lang":"en","headings":[],"samples":["Line"]}""")
                        tail.startsWith("scanBlocks(") -> JSONObject.quote("""{"total":1,"translated":0,"remaining":1}""")
                        tail.startsWith("drainPriorityBatch(") -> {
                            pollCount.incrementAndGet()
                            JSONObject.quote("""{"total":1,"translated":0,"remaining":1,"items":[{"id":"t1","text":"Line","hash":"h","tagCount":0}]}""")
                        }
                        else -> JSONObject.quote("ok")
                    }
                },
                isIncognitoProvider = { false },
                tabUrlProvider = { "https://example.com" },
                cacheGet = { emptyMap() },
                cachePut = { },
                glossaryGet = { emptyList() },
                glossaryUpsert = { _, _, _ -> },
                glossaryDelete = { },
                pollIntervalMs = 20L,
            )

            controller.startOrResume("tab-c")
            kotlinx.coroutines.withTimeout(2_000L) { pass2Started.await() }
            val callsBeforeClear = pollCount.get()
            controller.clearTab("tab-c")
            delay(80L)
            assertEquals(callsBeforeClear, pollCount.get())
            assertEquals(TranslatePhase.Idle, controller.tabStates.value["tab-c"]?.phase)
            assertEquals(false, controller.tabStates.value["tab-c"]?.active)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun normalizeHostHandlesPrefixesAndNonWebSchemes() {
        assertEquals("example.com", PageTranslateCodec.normalizeHost("https://WWW.Example.COM/path?a=1#h"))
        assertEquals("", PageTranslateCodec.normalizeHost("about:blank"))
        assertEquals("", PageTranslateCodec.normalizeHost("data:text/html,hi"))
        assertEquals("", PageTranslateCodec.normalizeHost("javascript:void(0)"))
    }
}
