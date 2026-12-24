package com.github.gbandszxc.yuuka.ai

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AiMarkdownParserTest {
    @Test
    fun parsesHeadingsAndKeepsCssSelectorsAsParagraphs() {
        val md = """
            # Title One
            ## Title Two
            ### Title Three
            ###### Clamped Four
            #react-root
            ##selector-without-space
        """.trimIndent()

        val blocks = AiMarkdownParser.parse(md)
        assertEquals(5, blocks.size)
        assertEquals(MarkdownBlock.Heading(1, listOf(MarkdownInline.Text("Title One"))), blocks[0])
        assertEquals(MarkdownBlock.Heading(2, listOf(MarkdownInline.Text("Title Two"))), blocks[1])
        assertEquals(MarkdownBlock.Heading(3, listOf(MarkdownInline.Text("Title Three"))), blocks[2])
        assertEquals(MarkdownBlock.Heading(4, listOf(MarkdownInline.Text("Clamped Four"))), blocks[3])
        assertEquals(
            MarkdownBlock.Paragraph(listOf(MarkdownInline.Text("#react-root\n##selector-without-space"))),
            blocks[4],
        )
    }

    @Test
    fun parsesNestedListsOrderedListsAndContinuations() {
        val md = """
            - Root item
              continued line
              - Child dash
                * Grandchild star
            1. First step
            2) Second step
        """.trimIndent()

        val blocks = AiMarkdownParser.parse(md)
        assertEquals(1, blocks.size)
        val list = blocks[0] as MarkdownBlock.ListBlock
        assertEquals(5, list.items.size)
        assertEquals(0, list.items[0].indentLevel)
        assertNull(list.items[0].orderedMarker)
        assertEquals(listOf(MarkdownInline.Text("Root item\ncontinued line")), list.items[0].inlines)
        assertEquals(1, list.items[1].indentLevel)
        assertEquals(2, list.items[2].indentLevel)
        assertEquals("1.", list.items[3].orderedMarker)
        assertEquals("2)", list.items[4].orderedMarker)
    }

    @Test
    fun parsesFencedAndUnclosedStreamingCodeBlocks() {
        val closed = AiMarkdownParser.parse("```js\nconsole.log(1)\n```")
        assertEquals(listOf(MarkdownBlock.CodeBlock("js", "console.log(1)")), closed)

        val tilde = AiMarkdownParser.parse("~~~html\n<div>ok</div>\n~~~")
        assertEquals(listOf(MarkdownBlock.CodeBlock("html", "<div>ok</div>")), tilde)

        val streaming = AiMarkdownParser.parse("Intro\n```kotlin\nval x = 1\nval y = 2")
        assertEquals(2, streaming.size)
        assertEquals(MarkdownBlock.Paragraph(listOf(MarkdownInline.Text("Intro"))), streaming[0])
        assertEquals(MarkdownBlock.CodeBlock("kotlin", "val x = 1\nval y = 2"), streaming[1])
    }

    @Test
    fun parsesTablesWithEscapedPipesAndCodeSpans() {
        val md = """
            | Tool | Signature | Note |
            | :--- | :---: | ---: |
            | `eval` | `a \| b` | esc \| pipe |
            | `dom` | `foo|bar` | ok |
        """.trimIndent()

        val blocks = AiMarkdownParser.parse(md)
        assertEquals(1, blocks.size)
        val table = blocks[0] as MarkdownBlock.Table
        assertEquals(3, table.headers.size)
        assertEquals(2, table.rows.size)
        assertEquals(listOf(MarkdownInline.Code("eval")), table.rows[0][0])
        assertEquals(listOf(MarkdownInline.Code("a \\| b")), table.rows[0][1])
        assertEquals(listOf(MarkdownInline.Text("esc | pipe")), table.rows[0][2])
        assertEquals(listOf(MarkdownInline.Code("foo|bar")), table.rows[1][1])
    }

    @Test
    fun parsesBlockQuotesAndHorizontalRules() {
        val md = """
            > First line
            > - Bullet inside
            ---
            ***
        """.trimIndent()

        val blocks = AiMarkdownParser.parse(md)
        assertEquals(3, blocks.size)
        val quote = blocks[0] as MarkdownBlock.BlockQuote
        assertEquals(2, quote.blocks.size)
        assertTrue(quote.blocks[0] is MarkdownBlock.Paragraph)
        assertTrue(quote.blocks[1] is MarkdownBlock.ListBlock)
        assertEquals(MarkdownBlock.HorizontalRule, blocks[1])
        assertEquals(MarkdownBlock.HorizontalRule, blocks[2])
    }

    @Test
    fun parsesInlineFormattingLinksAndDoubleBackticks() {
        val inlines = AiMarkdownParser.parseInlines(
            "Use ``a `b` c``, **bold**, *em*, ***both***, ~~old~~, [docs](https://en.wikipedia.org/wiki/Foo_(bar)), \\*lit\\*, `unclosed",
        )
        assertTrue(inlines.contains(MarkdownInline.Code("a `b` c")))
        assertTrue(inlines.contains(MarkdownInline.Bold(listOf(MarkdownInline.Text("bold")))))
        assertTrue(inlines.contains(MarkdownInline.Italic(listOf(MarkdownInline.Text("em")))))
        assertTrue(
            inlines.contains(
                MarkdownInline.Bold(listOf(MarkdownInline.Italic(listOf(MarkdownInline.Text("both"))))),
            ),
        )
        assertTrue(inlines.contains(MarkdownInline.Strikethrough(listOf(MarkdownInline.Text("old")))))
        assertTrue(
            inlines.contains(
                MarkdownInline.Link(
                    listOf(MarkdownInline.Text("docs")),
                    "https://en.wikipedia.org/wiki/Foo_(bar)",
                ),
            ),
        )
        assertTrue(inlines.any { it is MarkdownInline.Text && it.value.contains("*lit*") })
        assertTrue(inlines.any { it is MarkdownInline.Text && it.value.contains("`unclosed") })
    }

    @Test
    fun preservesSnakeCaseAndDunderIdentifiersWithoutEmphasis() {
        val line = "Called get_console_logs, eval_js, and window.__yuukaDevToolsAi for __debug__ check"
        val inlines = AiMarkdownParser.parseInlines(line)
        assertEquals(
            listOf(
                MarkdownInline.Text("Called get_console_logs, eval_js, and window.__yuukaDevToolsAi for "),
                MarkdownInline.Bold(listOf(MarkdownInline.Text("debug"))),
                MarkdownInline.Text(" check"),
            ),
            inlines,
        )
    }

    @Test
    fun parsesRealisticDevToolsReport() {
        val report = """
            # X (x.com) 技术栈分析

            ## 前端框架
            - **React + React Native Web**：证据很充分
              - 挂载根节点是 `#react-root`（`body > div#react-root`）
              - `<head>` 里有 `#react-native-stylesheet`
              - 打包器为 `webpack`，调用 `get_console_logs` 无报错
        """.trimIndent()

        val blocks = AiMarkdownParser.parse(report)
        assertEquals(3, blocks.size)
        assertTrue(blocks[0] is MarkdownBlock.Heading)
        assertTrue(blocks[1] is MarkdownBlock.Heading)
        val list = blocks[2] as MarkdownBlock.ListBlock
        assertEquals(4, list.items.size)
        assertEquals(0, list.items[0].indentLevel)
        assertEquals(1, list.items[1].indentLevel)
        assertTrue(list.items[1].inlines.contains(MarkdownInline.Code("#react-root")))
        assertTrue(list.items[1].inlines.contains(MarkdownInline.Code("body > div#react-root")))
    }

    @Test
    fun managesPerTabSessionHistoryTransitions() {
        var state = DevToolsTabAiState.initial(
            tabId = "tab-1",
            sessionId = "s1",
            initialSessionExtra = DevToolsSessionExtra(),
            initialTabExtra = Unit,
            now = 100L,
        )
        assertEquals(state, state.startNewSession("s2", now = 200L, newExtra = DevToolsSessionExtra()))

        state = state.updateSession("s1") {
            it.copy(
                messages = listOf(
                    AgentMessage.User("u1", "Check console errors"),
                    AgentMessage.Assistant("a1", text = "Checking...", isStreaming = true),
                ),
                running = true,
                extra = it.extra.copy(approvalMode = JsApprovalMode.AutoAllowSession),
                updatedAt = 150L,
            )
        }
        state = state.startNewSession("s2", now = 200L, newExtra = DevToolsSessionExtra())
        assertEquals("s2", state.activeSessionId)
        assertEquals(2, state.sessions.size)
        assertEquals(JsApprovalMode.Ask, state.activeSession.approvalMode)
        val archived = state.sessions.first { it.sessionId == "s1" }
        assertFalse(archived.running)
        assertFalse((archived.messages[1] as AgentMessage.Assistant).isStreaming)
        assertTrue(state.hasOtherSavedSessions)
        assertEquals("Check console errors", archived.displayTitle)
        assertEquals(1, archived.turnCount)

        state = state.selectSession("s1")
        assertEquals("s1", state.activeSessionId)
        assertEquals(1, state.sessions.size)

        val afterDeleteLast = state.deleteSession("s1", fallbackSessionId = "s-fallback", now = 300L)
        assertNull(afterDeleteLast)
    }

    @Test
    fun enforcesMaxSessionsPerTabAndSelectsMostRecentOnActiveDelete() {
        var state = DevToolsTabAiState.initial(
            tabId = "tab-1",
            sessionId = "s0",
            initialSessionExtra = DevToolsSessionExtra(),
            initialTabExtra = Unit,
            now = 1L,
        )
        for (i in 1..22) {
            state = state.updateSession(state.activeSessionId) {
                it.copy(
                    messages = listOf(AgentMessage.User("u$i", "Query $i")),
                    updatedAt = i.toLong() * 10L,
                )
            }
            state = state.startNewSession("s$i", now = i.toLong() * 10L + 1L, newExtra = DevToolsSessionExtra())
        }
        assertEquals(AgentTabState.MAX_SESSIONS_PER_TAB, state.sessions.size)
        assertFalse(state.sessions.any { it.sessionId == "s0" })
        assertEquals("s22", state.activeSessionId)

        val afterDeleteActive = state.deleteSession("s22", fallbackSessionId = "fallback", now = 999L)
        assertNotNull(afterDeleteActive)
        assertEquals("s21", afterDeleteActive.activeSessionId)
    }

    @Test
    fun updatesProfileModelWhilePreservingKeyAndSelectingActive() {
        val first = AiProviderProfile(
            id = "p1",
            presetId = "deepseek",
            name = "DeepSeek",
            protocol = AiApiProtocol.OpenAiChat,
            baseUrl = "https://api.deepseek.com/v1",
            apiKey = "sk-secret",
            model = "deepseek-chat",
            extraParamsJson = """{"temperature":0.2}""",
            updatedAt = 100L,
        )
        val second = AiProviderProfile(
            id = "p2",
            presetId = "openai_chat",
            name = "OpenAI",
            protocol = AiApiProtocol.OpenAiChat,
            baseUrl = "https://api.openai.com/v1",
            apiKey = "sk-other",
            model = "gpt-5.4-mini",
            updatedAt = 101L,
        )
        val vault = AiProviderVault(activeId = "p2", activeChangedAt = 101L, records = listOf(first, second))
        val target = vault.profiles.first { it.id == "p1" }
        val updated = vault.upsert(target.copy(model = "deepseek-reasoner"), selectActive = true)

        assertEquals("p1", updated.activeProfile?.id)
        assertEquals("deepseek-reasoner", updated.activeProfile?.model)
        assertEquals("sk-secret", updated.activeProfile?.apiKey)
        assertEquals("""{"temperature":0.2}""", updated.activeProfile?.extraParamsJson)
    }
}
