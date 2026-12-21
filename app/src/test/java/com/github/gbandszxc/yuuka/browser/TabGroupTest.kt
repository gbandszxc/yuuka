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
    fun homeNavigationEntrySurvivesSessionRoundTrip() {
        val entry = HomeNavigationEntry(
            url = "https://example.org/post",
            title = "Post",
            canGoBack = true,
            canGoForward = false,
            isDesktopUa = true,
        )
        val home = BrowserTabState(
            id = "home",
            isDesktopUa = true,
            hasHomeBackTarget = true,
            homeEntry = entry,
        )

        val restored = listOf(home).regularSession(null).single().restoreTab()

        assertEquals(entry.url, restored.homeEntry?.url)
        assertEquals(entry.title, restored.homeEntry?.title)
        assertEquals(entry.canGoBack, restored.homeEntry?.canGoBack)
        assertEquals(entry.canGoForward, restored.homeEntry?.canGoForward)
        assertEquals(entry.isDesktopUa, restored.homeEntry?.isDesktopUa)
        assertTrue(restored.hasHomeBackTarget)
        assertFalse(restored.hasHomeForwardTarget)
    }
}
