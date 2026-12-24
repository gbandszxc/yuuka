package com.github.gbandszxc.yuuka.ui.browser

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.github.gbandszxc.yuuka.browser.BrowserTabState
import com.github.gbandszxc.yuuka.browser.TabGroup
import com.github.gbandszxc.yuuka.data.repository.MotionSpeedPreset
import com.github.gbandszxc.yuuka.ui.theme.YuukaMotionSpec
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TabSwitcherLayoutTest {
    @Test
    fun gridColumnCountAdaptsToCompactMediumAndWideWidths() {
        assertEquals(2, tabGridColumnCount(isCompactWidth = true, availableWidthDp = 360f))
        assertEquals(2, tabGridColumnCount(isCompactWidth = true, availableWidthDp = 599f))
        assertEquals(3, tabGridColumnCount(isCompactWidth = false, availableWidthDp = 600f))
        assertEquals(3, tabGridColumnCount(isCompactWidth = false, availableWidthDp = 759f))
        assertEquals(4, tabGridColumnCount(isCompactWidth = false, availableWidthDp = 760f))
        assertEquals(4, tabGridColumnCount(isCompactWidth = false, availableWidthDp = 1280f))
    }

    @Test
    fun initialScrollIndexTargetsActiveTabOrNewestEntryForEachMode() {
        assertEquals(0, tabSwitcherInitialScrollIndex(emptyList(), activeTabId = null, listMode = false))
        assertEquals(0, tabSwitcherInitialScrollIndex(emptyList(), activeTabId = "missing", listMode = true))

        val tabs = (1..5).map { BrowserTabState(id = "tab-$it") }

        assertEquals(0, tabSwitcherInitialScrollIndex(tabs, activeTabId = "tab-1", listMode = false))
        assertEquals(2, tabSwitcherInitialScrollIndex(tabs, activeTabId = "tab-3", listMode = false))
        assertEquals(4, tabSwitcherInitialScrollIndex(tabs, activeTabId = "tab-5", listMode = false))
        assertEquals(4, tabSwitcherInitialScrollIndex(tabs, activeTabId = null, listMode = false))
        assertEquals(4, tabSwitcherInitialScrollIndex(tabs, activeTabId = "other-group", listMode = false))

        assertEquals(4, tabSwitcherInitialScrollIndex(tabs, activeTabId = "tab-1", listMode = true))
        assertEquals(2, tabSwitcherInitialScrollIndex(tabs, activeTabId = "tab-3", listMode = true))
        assertEquals(0, tabSwitcherInitialScrollIndex(tabs, activeTabId = "tab-5", listMode = true))
        assertEquals(0, tabSwitcherInitialScrollIndex(tabs, activeTabId = null, listMode = true))
        assertEquals(0, tabSwitcherInitialScrollIndex(tabs, activeTabId = "other-group", listMode = true))
    }

    @Test
    fun autoGroupNamingUsesSharedBrandOrSequentialFallback() {
        assertEquals("Github", extractGroupBrandName("https://www.github.com/user/repo"))
        assertEquals("Bilibili", extractGroupBrandName("https://m.bilibili.com/video/BV1"))
        assertEquals("Example", extractGroupBrandName("https://docs.example.co.uk/guide"))
        assertNull(extractGroupBrandName("https://127.0.0.1:8080/"))
        assertNull(extractGroupBrandName("http://localhost:3000"))
        assertNull(extractGroupBrandName("data:text/html,<h1>Hi</h1>"))

        val gh1 = BrowserTabState("1", url = "https://github.com/a", isHome = false)
        val gh2 = BrowserTabState("2", url = "https://www.github.com/b", isHome = false)
        val other = BrowserTabState("3", url = "https://example.org/", isHome = false)
        val home = BrowserTabState("4")

        assertEquals("Github", suggestAutoTabGroupName(listOf(gh1, gh2), emptySet(), "分组"))
        assertEquals("Github 2", suggestAutoTabGroupName(listOf(gh1, gh2), setOf("Github"), "分组"))
        assertEquals("分组 1", suggestAutoTabGroupName(listOf(gh1, other), emptySet(), "分组"))
        assertEquals("分组 2", suggestAutoTabGroupName(listOf(gh1), setOf("分组 1"), "分组"))
        assertEquals("Group 1", suggestAutoTabGroupName(listOf(gh1, home), emptySet(), "Group"))
        assertEquals("分组 2", suggestAutoTabGroupName(listOf(other), emptySet(), "分组", setOf("分组 1")))
    }

    @Test
    fun resolveTabDragIntentHonorsGroupBarPriorityMergeCoreHysteresisAndReorder() {
        val defaultGroup = TabGroup(false)
        val work = TabGroup(false, "Work")
        val tabs = listOf(
            BrowserTabState("a", group = defaultGroup),
            BrowserTabState("b", group = defaultGroup),
        )
        val slots = mapOf(
            "a" to Rect(0f, 300f, 200f, 500f),
            "b" to Rect(220f, 300f, 420f, 500f),
        )
        val groupTargets = listOf(
            TabGroupDropTarget(defaultGroup, Rect(20f, 100f, 140f, 160f)),
            TabGroupDropTarget(work, Rect(160f, 100f, 280f, 160f)),
            TabGroupDropTarget(null, Rect(320f, 100f, 400f, 160f)),
        )

        assertEquals(
            TabDragIntent.DropToGroup(work),
            resolveTabDragIntent(
                pointer = Offset(220f, 130f),
                draggedTabId = "a",
                visualTabs = tabs,
                slotRects = slots,
                groupTargets = groupTargets,
                groupBarBandBottom = 180f,
                currentGroup = defaultGroup,
                allowStackMerge = true,
                armedMergeTargetId = null,
                magneticMarginPx = 20f,
            ),
        )
        assertEquals(
            TabDragIntent.DropToNewGroup,
            resolveTabDragIntent(
                pointer = Offset(360f, 130f),
                draggedTabId = "a",
                visualTabs = tabs,
                slotRects = slots,
                groupTargets = groupTargets,
                groupBarBandBottom = 180f,
                currentGroup = defaultGroup,
                allowStackMerge = true,
                armedMergeTargetId = null,
                magneticMarginPx = 20f,
            ),
        )
        assertEquals(
            TabDragIntent.None,
            resolveTabDragIntent(
                pointer = Offset(80f, 130f),
                draggedTabId = "a",
                visualTabs = tabs,
                slotRects = slots,
                groupTargets = groupTargets,
                groupBarBandBottom = 180f,
                currentGroup = defaultGroup,
                allowStackMerge = true,
                armedMergeTargetId = null,
                magneticMarginPx = 20f,
            ),
        )

        assertEquals(
            TabDragIntent.MergePending("b"),
            resolveTabDragIntent(
                pointer = Offset(320f, 400f),
                draggedTabId = "a",
                visualTabs = tabs,
                slotRects = slots,
                groupTargets = groupTargets,
                groupBarBandBottom = 180f,
                currentGroup = defaultGroup,
                allowStackMerge = true,
                armedMergeTargetId = null,
                magneticMarginPx = 20f,
            ),
        )
        assertEquals(
            TabDragIntent.ReorderPending(1),
            resolveTabDragIntent(
                pointer = Offset(235f, 400f),
                draggedTabId = "a",
                visualTabs = tabs,
                slotRects = slots,
                groupTargets = groupTargets,
                groupBarBandBottom = 180f,
                currentGroup = defaultGroup,
                allowStackMerge = true,
                armedMergeTargetId = null,
                magneticMarginPx = 20f,
            ),
        )
        assertEquals(
            TabDragIntent.MergeArmed("b"),
            resolveTabDragIntent(
                pointer = Offset(250f, 400f),
                draggedTabId = "a",
                visualTabs = tabs,
                slotRects = slots,
                groupTargets = groupTargets,
                groupBarBandBottom = 180f,
                currentGroup = defaultGroup,
                allowStackMerge = true,
                armedMergeTargetId = "b",
                magneticMarginPx = 20f,
            ),
        )
        assertEquals(
            TabDragIntent.ReorderPending(1),
            resolveTabDragIntent(
                pointer = Offset(230f, 400f),
                draggedTabId = "a",
                visualTabs = tabs,
                slotRects = slots,
                groupTargets = groupTargets,
                groupBarBandBottom = 180f,
                currentGroup = defaultGroup,
                allowStackMerge = true,
                armedMergeTargetId = "b",
                magneticMarginPx = 20f,
            ),
        )
        assertEquals(
            TabDragIntent.Reorder(1),
            resolveTabDragIntent(
                pointer = Offset(320f, 400f),
                draggedTabId = "a",
                visualTabs = tabs,
                slotRects = slots,
                groupTargets = groupTargets,
                groupBarBandBottom = 180f,
                currentGroup = work,
                allowStackMerge = false,
                armedMergeTargetId = null,
                magneticMarginPx = 20f,
            ),
        )
    }

    @Test
    fun listCoordinatesEdgeScrollAndMergeDwellFollowMotionSettings() {
        assertEquals(380f, listItemTopInContainer(itemOffset = 0, itemSize = 120, viewportHeight = 500, reverseLayout = true))
        assertEquals(260f, listItemTopInContainer(itemOffset = 120, itemSize = 120, viewportHeight = 500, reverseLayout = true))
        assertEquals(120f, listItemTopInContainer(itemOffset = 120, itemSize = 120, viewportHeight = 500, reverseLayout = false))

        assertEquals(0f, computeVerticalEdgeScrollPx(210f, 200f, 600f, 40f, 16f, inGroupBar = true))
        assertTrue(computeVerticalEdgeScrollPx(210f, 200f, 600f, 40f, 16f, inGroupBar = false) < 0f)
        assertTrue(computeVerticalEdgeScrollPx(590f, 200f, 600f, 40f, 16f, inGroupBar = false) > 0f)

        val snappy = mergeDwellDurationMs(YuukaMotionSpec(MotionSpeedPreset.Snappy, systemAnimationsEnabled = true))
        val balanced = mergeDwellDurationMs(YuukaMotionSpec(MotionSpeedPreset.Balanced, systemAnimationsEnabled = true))
        val gentle = mergeDwellDurationMs(YuukaMotionSpec(MotionSpeedPreset.Gentle, systemAnimationsEnabled = true))
        val disabled = mergeDwellDurationMs(YuukaMotionSpec(MotionSpeedPreset.Balanced, systemAnimationsEnabled = false))
        assertTrue(snappy < balanced)
        assertTrue(balanced < gentle)
        assertEquals(280L, disabled)

        val reorderSnappy = reorderDwellDurationMs(YuukaMotionSpec(MotionSpeedPreset.Snappy, systemAnimationsEnabled = true))
        val reorderBalanced = reorderDwellDurationMs(YuukaMotionSpec(MotionSpeedPreset.Balanced, systemAnimationsEnabled = true))
        val reorderGentle = reorderDwellDurationMs(YuukaMotionSpec(MotionSpeedPreset.Gentle, systemAnimationsEnabled = true))
        val reorderDisabled = reorderDwellDurationMs(YuukaMotionSpec(MotionSpeedPreset.Balanced, systemAnimationsEnabled = false))
        assertTrue(reorderSnappy < reorderBalanced)
        assertTrue(reorderBalanced < reorderGentle)
        assertEquals(140L, reorderDisabled)
    }
}
