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

    @Test
    fun reorderGroupReordersOnlyTargetGroupWhilePreservingOtherSlots() {
        val defaultGroup = TabGroup(false)
        val work = TabGroup(false, "Work")
        val incog = TabGroup(true)
        val tabs = listOf(
            BrowserTabState("d1", group = defaultGroup),
            BrowserTabState("w1", group = work),
            BrowserTabState("i1", group = incog),
            BrowserTabState("d2", group = defaultGroup),
            BrowserTabState("d3", group = defaultGroup),
        )

        val reordered = tabs.reorderGroup(defaultGroup, listOf("d3", "d1"))
        assertEquals(listOf("d3", "w1", "i1", "d1", "d2"), reordered.map { it.id })
        assertEquals(listOf(defaultGroup, work, incog, defaultGroup, defaultGroup), reordered.map { it.group })
        assertTrue(tabs.reorderGroup(defaultGroup, listOf("d1", "d2", "d3")) === tabs)
    }

    @Test
    fun moveTabsToGroupAndRestoreLayoutRespectModeBoundariesAndSurvivingTabs() {
        val defaultGroup = TabGroup(false)
        val work = TabGroup(false, "Work")
        val incog = TabGroup(true)
        val initial = listOf(
            BrowserTabState("d1", group = defaultGroup),
            BrowserTabState("w1", group = work),
            BrowserTabState("i1", group = incog),
            BrowserTabState("d2", group = defaultGroup),
            BrowserTabState("d3", group = defaultGroup),
        )
        val snapshot = TabLayoutSnapshot(initial.map { it.id to it.group })

        val movedToExisting = initial.moveTabsToGroup(listOf("d1", "d3", "i1"), work)
        assertEquals(listOf("w1", "d1", "d3", "i1", "d2"), movedToExisting.map { it.id })
        assertEquals(work, movedToExisting.first { it.id == "d1" }.group)
        assertEquals(work, movedToExisting.first { it.id == "d3" }.group)
        assertEquals(incog, movedToExisting.first { it.id == "i1" }.group)

        val newGroup = TabGroup(false, "GitHub")
        val movedToNew = initial.moveTabsToGroup(listOf("d2", "d1"), newGroup)
        assertEquals(listOf("w1", "i1", "d3", "d2", "d1"), movedToNew.map { it.id })
        assertEquals(newGroup, movedToNew.last().group)

        assertTrue(movedToNew.moveTabsToGroup(listOf("d2", "d1"), newGroup) === movedToNew)

        val afterMutations = movedToNew.filterNot { it.id == "d3" } + BrowserTabState("new1", group = defaultGroup)
        val restored = afterMutations.restoreLayout(snapshot)
        assertEquals(listOf("d1", "w1", "i1", "d2", "new1"), restored.map { it.id })
        assertEquals(defaultGroup, restored.first { it.id == "d1" }.group)
        assertEquals(defaultGroup, restored.first { it.id == "d2" }.group)
        assertEquals(work, restored.first { it.id == "w1" }.group)
    }
}
