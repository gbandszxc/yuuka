package com.github.gbandszxc.yuuka.browser

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TabGroupTest {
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
}
