package com.github.gbandszxc.yuuka.browser

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TabGroupTest {
    @Test
    fun onlyRegularWebPagesAndHomeTabsSurviveRestartInTheirOriginalOrder() {
        val group = TabGroup(false, "Posts")
        val home = BrowserTabState("a")
        val link = BrowserTabState("b", "https://example.org/post", "Post", isHome = false, group = group, isDesktopUa = true)
        val hidden = link.copy(id = "c", group = TabGroup(true, "Private"))
        val child = link.copy(id = "d", openerTabId = link.id)
        val saved = listOf(home, link, hidden, child).regularSession(link.id)
        assertEquals(listOf(home, link, child), saved.map { it.restoreTab() })
        assertEquals(link.id, saved.single { it.selected }.id)
        assertTrue(listOf(hidden).regularSession(hidden.id).isEmpty())
        for (url in listOf("javascript:alert(1)", "https://user:secret@example.org/")) {
            assertEquals("", listOf(link.copy(url = url)).regularSession(null).single().url)
            assertTrue(saved.last().copy(url = url).restoreTab().isHome)
        }
    }

    @Test
    fun closingAndReturningToAnOpenerRespectGroupsAndPrivateMode() {
        val parent = BrowserTabState("parent", group = TabGroup(false, "Videos"))
        val child = parent.copy(id = "child", openerTabId = parent.id)
        val personal = BrowserTabState("personal", group = TabGroup(true, "Videos"))
        val other = BrowserTabState("other", group = TabGroup(false, "Posts"))
        val tabs = listOf(parent, child, personal, other)

        assertEquals(parent, tabs.nextTabAfterClosing(1))
        assertEquals(other, tabs.nextTabAfterClosing(1, setOf("parent", "child")))
        assertEquals(null, tabs.nextTabAfterClosing(1, setOf("parent", "child", "other")))
        assertEquals(other, tabs.drop(1).nextTabAfterClosing(0))
        assertEquals(null, listOf(child, personal).nextTabAfterClosing(0))
        assertTrue(child.hasOpener(tabs))
        assertFalse(child.copy(group = other.group).hasOpener(tabs))
        assertFalse(child.copy(group = personal.group).hasOpener(tabs))
    }

    @Test
    fun fullHomeAndWebHistoryChainSurvivesSessionRoundTripAtEveryCursor() {
        val a = "https://example.org/a"
        val b = "https://example.org/b"
        val baseHistory = TabHistory(
            entries = listOf(
                TabHistoryEntry.Home,
                TabHistoryEntry(a, "Page A"),
                TabHistoryEntry.Home,
                TabHistoryEntry(b, "Page B"),
            ),
            currentIndex = 0,
        )

        for (cursor in baseHistory.entries.indices) {
            val current = baseHistory.entries[cursor]
            val tab = BrowserTabState(
                id = "tab-$cursor",
                url = current.url,
                title = current.title,
                isHome = current.isHome,
                isDesktopUa = cursor % 2 == 1,
                history = baseHistory.copy(currentIndex = cursor),
            )
            val saved = listOf(tab).regularSession(tab.id).single()
            val restored = saved.restoreTab()

            assertEquals(tab.history, restored.history)
            assertEquals(current.isHome, restored.isHome)
            assertEquals(current.url, restored.url)
            assertEquals(current.title, restored.title)
            assertEquals(cursor > 0, restored.canGoBack)
            assertEquals(cursor < baseHistory.entries.lastIndex, restored.canGoForward)
        }
    }

    @Test
    fun legacyEmptyHistoryJsonAndInvalidUrlsFallBackSafely() {
        val legacy = listOf(
            BrowserTabState("web", "https://example.org/post", "Post", isHome = false),
        ).regularSession("web").single().copy(historyJson = "", historyIndex = 0)
        val restoredLegacy = legacy.restoreTab()
        assertEquals("https://example.org/post", restoredLegacy.url)
        assertEquals("Post", restoredLegacy.title)
        assertFalse(restoredLegacy.canGoBack)
        assertFalse(restoredLegacy.canGoForward)

        val poisoned = legacy.copy(
            historyJson = """[{"u":""},{"u":"javascript:alert(1)"},{"u":"https://example.org/post","t":"Post"}]""",
            historyIndex = 2,
        )
        val restoredPoisoned = poisoned.restoreTab()
        assertEquals("https://example.org/post", restoredPoisoned.url)
        assertFalse(restoredPoisoned.canGoBack)

        val sanitized = TabHistory(
            entries = listOf(
                TabHistoryEntry.Home,
                TabHistoryEntry("javascript:alert(1)", "Bad"),
                TabHistoryEntry.Home,
                TabHistoryEntry("https://example.org/b", "B"),
            ),
            currentIndex = 3,
        ).sanitized()
        assertEquals(listOf("", "https://example.org/b"), sanitized.entries.map { it.url })
        assertEquals(1, sanitized.currentIndex)
    }
}
