package com.github.gbandszxc.yuuka.ai

import com.github.gbandszxc.yuuka.browser.DevToolsNetworkEntry
import com.github.gbandszxc.yuuka.plugin.ConsoleLogEntry
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DevToolsAgentToolsTest {
    @Test
    fun filterConsoleLogsIsolatesTabFiltersLevelQueryAndPaginates() {
        val logs = listOf(
            ConsoleLogEntry("1", "t1", "error", "Uncaught TypeError", "app.js", 10L),
            ConsoleLogEntry("2", "t2", "error", "Other tab error", "other.js", 11L),
            ConsoleLogEntry("3", "t1", "warn", "Deprecated API", "vendor.js", 12L),
            ConsoleLogEntry("4", "t1", "error", "Network failed", "api.js", 13L),
            ConsoleLogEntry("5", "t1", "log", "App mounted", "app.js", 14L),
        )
        val errors = filterConsoleLogs(logs, "t1", "error", "", offset = 0, limit = 1)
        assertEquals(2, errors.getInt("total"))
        assertTrue(errors.getBoolean("hasMore"))
        assertEquals("1", errors.getJSONArray("items").getJSONObject(0).getString("id"))

        val bySource = filterConsoleLogs(logs, "t1", "all", "APP.JS", offset = 0, limit = 10)
        assertEquals(2, bySource.getInt("total"))
        assertFalse(bySource.getBoolean("hasMore"))
    }

    @Test
    fun filterNetworkEntriesHandlesStatusTypeQueryAndInPageIdPreference() {
        val entries = listOf(
            DevToolsNetworkEntry("k1", "t1", "GET", "https://ex.com/api/list", "fetch", status = 200, responsePreview = "{}"),
            DevToolsNetworkEntry("k2", "t1", "POST", "https://ex.com/api/save", "xhr", status = 500),
            DevToolsNetworkEntry("k3", "t1", "GET", "https://ex.com/missing", "fetch", status = 404),
            DevToolsNetworkEntry("k4", "t1", "GET", "https://ex.com/offline", "fetch", status = 0),
            DevToolsNetworkEntry("k5", "t1", "GET", "https://ex.com/pending", "js", status = null),
        )
        val map = mapOf("k1" to "n1", "k2" to "n2")
        val failed = filterNetworkEntries(entries, { map[it] }, "fetch_xhr", "failed", "", offset = 0, limit = 10)
        assertEquals(3, failed.getInt("total"))
        assertEquals("n2", failed.getJSONArray("items").getJSONObject(0).getString("id"))
        assertTrue(failed.getJSONArray("items").getJSONObject(0).getBoolean("hasBody"))
        assertEquals("k3", failed.getJSONArray("items").getJSONObject(1).getString("id"))
        assertFalse(failed.getJSONArray("items").getJSONObject(1).getBoolean("hasBody"))

        val serverErrors = filterNetworkEntries(entries, { map[it] }, "all", "5xx", "post", offset = 0, limit = 10)
        assertEquals(1, serverErrors.getInt("total"))
        assertEquals("n2", serverErrors.getJSONArray("items").getJSONObject(0).getString("id"))

        val clientErrors = filterNetworkEntries(entries, { map[it] }, "all", "4xx", "", offset = 0, limit = 10)
        assertEquals(1, clientErrors.getInt("total"))
        assertEquals("k3", clientErrors.getJSONArray("items").getJSONObject(0).getString("id"))
    }

    @Test
    fun maskSensitiveStorageValueMasksKeysAndJwtsUnlessBypassed() {
        assertEquals("[masked len=5]", maskSensitiveStorageValue("apiKey", "12345", false, false))
        assertEquals(
            "[masked len=16, preview=abcd...34]",
            maskSensitiveStorageValue("auth_token", "abcdefghij123434", false, false),
        )
        val fakeJwt = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTYifQ.signature123"
        assertTrue(maskSensitiveStorageValue("profile_blob", fakeJwt, false, false).startsWith("[masked len="))
        assertEquals(fakeJwt, maskSensitiveStorageValue("profile_blob", fakeJwt, includeSensitive = false, exactKeyRequested = true))
        assertEquals("secret12345", maskSensitiveStorageValue("password", "secret12345", includeSensitive = true, exactKeyRequested = false))
        assertEquals("dark", maskSensitiveStorageValue("theme", "dark", false, false))
    }

    @Test
    fun sliceTextSupportsPaginationLiteralGrepAndRegexGrep() {
        val sample = (1..10).joinToString("\r\n") { "line $it content" }
        val page = sliceText(sample, "", offset = 0, limit = 200)
        assertEquals("slice", page.getString("mode"))
        assertEquals(10, page.getInt("totalLines"))
        assertFalse(page.getBoolean("hasMore"))

        val literal = sliceText("a\nbeta\nc\nd\ne\nbeta2\nf", "BETA", offset = 0, limit = 200)
        assertEquals("grep", literal.getString("mode"))
        assertEquals(2, literal.getInt("matchedLines"))
        assertEquals("1: a\n2: beta\n3: c\n---\n5: e\n6: beta2\n7: f", literal.getString("content"))

        val regex = sliceText("err=404\nok=200\nERR=503", "/err=\\d+/i", offset = 0, limit = 200)
        assertEquals(2, regex.getInt("matchedLines"))

        val badRegex = sliceText("abc", "/[unclosed/", offset = 0, limit = 200)
        assertEquals("invalid_regex", badRegex.getString("error"))

        val pastEnd = sliceText("hello", "", offset = 999, limit = 200)
        assertEquals("", pastEnd.getString("content"))
        assertFalse(pastEnd.getBoolean("hasMore"))
    }

    @Test
    fun toolsExposeStableOrderAndHandleNetworkFallbackEvalGuidesStorageAndContext() = runBlocking {
        val bridge = FakeBridge()
        val tools = DevToolsAgentTools(bridge)

        assertEquals(
            listOf(
                "get_page_state",
                "query_dom",
                "read_content",
                "get_console_logs",
                "get_network_requests",
                "read_storage",
                "highlight_element",
                "eval_js",
                "load_guide",
            ),
            tools.specs.map { it.name },
        )
        assertEquals(listOf("eval_js"), tools.specs.filter { it.requiresApproval }.map { it.name })

        bridge.jsHandler = { script ->
            when {
                script.contains("readSlice('network_body', \"n1\"") -> JSONObject.quote("""{"mode":"slice","content":"full-body"}""")
                script.contains("readSlice('network_body', \"n2\"") -> JSONObject.quote("""{"error":"not_in_buffer"}""")
                script.contains("pageOverview") -> JSONObject.quote(
                    """{"url":"https://ex.com/a","title":"Page A","readyState":"complete","viewport":{"w":390,"h":844,"dpr":3,"scrollX":0,"scrollY":10,"scrollH":1200},"domNodes":120}""",
                )
                script.contains("readStorage(\"local\"") -> JSONObject.quote(
                    """{"total":2,"offset":0,"limit":30,"hasMore":false,"items":[{"k":"authToken","v":"tok_1234567890"},{"k":"lang","v":"zh"}]}""",
                )
                else -> "null"
            }
        }

        val hit = tools.execute(
            ToolCall("c1", "read_content", """{"target":"network_body","id_or_selector":"k1"}"""),
        )
        assertFalse(hit.isError)
        assertTrue(hit.output.contains("full-body"))

        val fallback = tools.execute(
            ToolCall("c2", "read_content", """{"target":"network_body","id_or_selector":"k2"}"""),
        )
        assertFalse(fallback.isError)
        val fallbackJson = JSONObject(fallback.output)
        assertEquals("fallback_preview", fallbackJson.getString("source"))
        assertEquals("(fallback preview)", fallbackJson.getString("note"))
        assertEquals("preview-body-2", fallbackJson.getString("content"))

        val validTopic = DevToolsAgentPrompts.GUIDE_TOPICS.first()
        val guideOk = tools.execute(ToolCall("c3", "load_guide", """{"topic":"$validTopic"}"""))
        assertFalse(guideOk.isError)
        assertTrue(guideOk.output.isNotBlank())

        val guideBad = tools.execute(ToolCall("c4", "load_guide", """{"topic":"nonexistent_topic"}"""))
        assertTrue(guideBad.isError)

        val evalRes = tools.execute(ToolCall("c5", "eval_js", """{"code":"1+1","reason":"check","timeout_ms":99999}"""))
        assertFalse(evalRes.isError)
        assertEquals("2", evalRes.output)
        assertEquals(30000L, bridge.lastEvalTimeout)

        val cookies = tools.execute(ToolCall("c6", "read_storage", """{"kind":"cookies"}"""))
        assertFalse(cookies.isError)
        val cookieItems = JSONObject(cookies.output).getJSONArray("items")
        assertTrue(cookieItems.getJSONObject(0).getString("v").startsWith("[masked len="))
        assertEquals("light", cookieItems.getJSONObject(1).getString("v"))

        val local = tools.execute(ToolCall("c7", "read_storage", """{"kind":"local"}"""))
        assertFalse(local.isError)
        val localItems = JSONObject(local.output).getJSONArray("items")
        assertTrue(findItem(localItems, "authToken").startsWith("[masked len="))
        assertEquals("zh", findItem(localItems, "lang"))

        val (initialHeader, url1) = tools.buildUserContextHeader("", "#hero")
        assertEquals("https://ex.com/a", url1)
        assertTrue(initialHeader.contains("URL: https://ex.com/a"))
        assertTrue(initialHeader.contains("Selected: #hero"))
        assertTrue(initialHeader.contains("Console: 1 errors"))
        assertTrue(initialHeader.contains("Network failed: 1"))
        assertTrue(initialHeader.contains("adblock,devtools"))
        assertTrue(initialHeader.contains("HelperScript"))

        val (deltaHeader, url2) = tools.buildUserContextHeader(url1, null)
        assertEquals("https://ex.com/a", url2)
        assertTrue(deltaHeader.startsWith("[Context unchanged"))
    }

    @Test
    fun visionToolsRegisteredOnlyWhenEnabledAndListImagesDelegatesToRuntime() = runBlocking {
        val tempDir = java.nio.file.Files.createTempDirectory("yuuka-dt-vision-").toFile()
        try {
            val bridge = FakeBridge()
            val store = SessionImageStore(tempDir)
            val withoutVision = DevToolsAgentTools(bridge, visionEnabled = false, imageStore = store, sessionKey = "dt_1")
            assertFalse(withoutVision.specs.any { it.name == "capture_page_screenshot" })
            assertFalse(withoutVision.specs.any { it.name == "inspect_page_image" })

            val withVision = DevToolsAgentTools(bridge, visionEnabled = true, imageStore = store, sessionKey = "dt_1")
            assertTrue(withVision.specs.any { it.name == "capture_page_screenshot" })
            assertTrue(withVision.specs.any { it.name == "inspect_page_image" })

            bridge.jsHandler = { script ->
                if (script.contains("listImages(0, 10)")) {
                    JSONObject.quote("""{"total":1,"offset":0,"limit":10,"hasMore":false,"items":[{"selector":"img.logo","kind":"img"}]}""")
                } else {
                    "null"
                }
            }
            val listResult = withVision.execute(
                ToolCall("v1", "inspect_page_image", """{"mode":"list","offset":0,"limit":10}"""),
            )
            assertFalse(listResult.isError)
            assertTrue(listResult.output.contains("img.logo"))
            assertTrue(DevToolsAgentPrompts.systemPrompt(visionEnabled = true).contains("capture_page_screenshot"))
            assertFalse(DevToolsAgentPrompts.systemPrompt(visionEnabled = false).contains("capture_page_screenshot"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun findItem(items: JSONArray, key: String): String {
        for (i in 0 until items.length()) {
            val row = items.getJSONObject(i)
            if (row.getString("k") == key) return row.getString("v")
        }
        error("Missing key $key")
    }

    private class FakeBridge : DevToolsPageBridge {
        override val tabId: String = "t1"
        var jsHandler: (String) -> String? = { null }
        var lastEvalTimeout: Long = 0L

        override fun tabUrl(): String = "https://ex.com/a"
        override fun tabTitle(): String = "Page A"
        override fun consoleLogs(): List<ConsoleLogEntry> = listOf(
            ConsoleLogEntry("l1", "t1", "error", "boom", "a.js", 1L),
        )
        override fun networkEntries(): List<DevToolsNetworkEntry> = listOf(
            DevToolsNetworkEntry("k1", "t1", "GET", "https://ex.com/1", "fetch", status = 200, responsePreview = "p1"),
            DevToolsNetworkEntry("k2", "t1", "GET", "https://ex.com/2", "fetch", status = 500, responsePreview = "preview-body-2"),
        )
        override fun inPageNetworkId(entryId: String): String? = when (entryId) {
            "k1" -> "n1"
            "k2" -> "n2"
            else -> null
        }
        override fun enabledPluginIds(): Set<String> = setOf("devtools", "adblock")
        override fun matchedUserscriptNames(url: String): List<String> = listOf("HelperScript")
        override fun cookiesForUrl(url: String): List<Pair<String, String>> = listOf(
            "session_id" to "secret_cookie_value",
            "theme" to "light",
        )
        override suspend fun evaluateJs(script: String): String? = jsHandler(script)
        override suspend fun evaluateAsync(code: String, timeoutMs: Long): String {
            lastEvalTimeout = timeoutMs
            return """{"ok":true,"value":"2"}"""
        }
    }
}
