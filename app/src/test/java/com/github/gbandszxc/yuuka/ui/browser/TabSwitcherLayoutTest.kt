package com.github.gbandszxc.yuuka.ui.browser

import androidx.compose.animation.core.LinearEasing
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

    @Test
    fun batchCloseDurationScalesWithMotionPresetAndCapsStagger() {
        val snappy = YuukaMotionSpec(MotionSpeedPreset.Snappy, systemAnimationsEnabled = true)
        val balanced = YuukaMotionSpec(MotionSpeedPreset.Balanced, systemAnimationsEnabled = true)
        val gentle = YuukaMotionSpec(MotionSpeedPreset.Gentle, systemAnimationsEnabled = true)
        val disabled = YuukaMotionSpec(MotionSpeedPreset.Balanced, systemAnimationsEnabled = false)

        assertEquals(0, batchCloseDurationMs(visibleCount = 4, motion = disabled))
        assertTrue(batchCloseDurationMs(visibleCount = 4, motion = snappy) < batchCloseDurationMs(visibleCount = 4, motion = balanced))
        assertTrue(batchCloseDurationMs(visibleCount = 4, motion = balanced) < batchCloseDurationMs(visibleCount = 4, motion = gentle))
        assertEquals(batchCloseDurationMs(visibleCount = 6, motion = balanced), batchCloseDurationMs(visibleCount = 20, motion = balanced))
    }

    @Test
    fun batchCloseTransformIsMonotonicStaggeredAndSeparatesCardVsListAxes() {
        val cardStart = computeBatchCloseItemTransform(0f, orderIndex = 0, visibleCount = 4, listMode = false, easing = LinearEasing)
        val cardEnd = computeBatchCloseItemTransform(1f, orderIndex = 3, visibleCount = 4, listMode = false, easing = LinearEasing)
        val cardOffscreen = computeBatchCloseItemTransform(0.1f, orderIndex = -1, visibleCount = 4, listMode = false, easing = LinearEasing)
        assertEquals(1f, cardStart.alpha, 0.0001f)
        assertEquals(1f, cardStart.scale, 0.0001f)
        assertEquals(0f, cardStart.translationYDp, 0.0001f)
        assertEquals(0f, cardStart.translationXFraction, 0.0001f)
        assertEquals(0f, cardEnd.alpha, 0.0001f)
        assertEquals(0.82f, cardEnd.scale, 0.0001f)
        assertEquals(16f, cardEnd.translationYDp, 0.0001f)
        assertEquals(0f, cardEnd.translationXFraction, 0.0001f)
        assertEquals(0f, cardOffscreen.alpha, 0.0001f)

        val cardFirstMid = computeBatchCloseItemTransform(0.4f, orderIndex = 0, visibleCount = 4, listMode = false, easing = LinearEasing)
        val cardLastMid = computeBatchCloseItemTransform(0.4f, orderIndex = 3, visibleCount = 4, listMode = false, easing = LinearEasing)
        assertTrue(cardFirstMid.alpha < cardLastMid.alpha)
        assertTrue(cardFirstMid.scale < cardLastMid.scale)
        assertTrue(cardFirstMid.translationYDp > cardLastMid.translationYDp)

        val listSamples = (0..20).map {
            computeBatchCloseItemTransform(it / 20f, orderIndex = 1, visibleCount = 4, listMode = true, easing = LinearEasing)
        }
        for (i in 1..listSamples.lastIndex) {
            assertTrue(listSamples[i].alpha <= listSamples[i - 1].alpha)
            assertTrue(listSamples[i].translationXFraction >= listSamples[i - 1].translationXFraction)
            assertEquals(0f, listSamples[i].translationYDp, 0.0001f)
        }
        assertEquals(0.24f, listSamples.last().translationXFraction, 0.0001f)
        assertEquals(0f, listSamples.last().alpha, 0.0001f)
    }

    @Test
    fun orderedVisibleClosingIdsOrdersGridAscendingListDescendingAndFallsBack() {
        val tabs = (1..4).map { BrowserTabState(id = "t$it") }
        val visible = listOf("t1" to 0, "t2" to 1, "t3" to 2, "t4" to 3)
        val targets = setOf("t1", "t3", "t4")

        assertEquals(listOf("t1", "t3", "t4"), orderedVisibleClosingIds(visible, targets, listMode = false, fallbackTabs = tabs))
        assertEquals(listOf("t4", "t3", "t1"), orderedVisibleClosingIds(visible, targets, listMode = true, fallbackTabs = tabs))
        assertEquals(listOf("t1", "t3", "t4"), orderedVisibleClosingIds(emptyList(), targets, listMode = false, fallbackTabs = tabs))
        assertEquals(listOf("t4", "t3", "t1"), orderedVisibleClosingIds(emptyList(), targets, listMode = true, fallbackTabs = tabs))
    }

    @Test
    fun singleCloseAndHeightHelpersMaintainContinuityAndBounds() {
        val snappy = YuukaMotionSpec(MotionSpeedPreset.Snappy, systemAnimationsEnabled = true)
        val balanced = YuukaMotionSpec(MotionSpeedPreset.Balanced, systemAnimationsEnabled = true)
        val gentle = YuukaMotionSpec(MotionSpeedPreset.Gentle, systemAnimationsEnabled = true)
        val disabled = YuukaMotionSpec(MotionSpeedPreset.Balanced, systemAnimationsEnabled = false)

        assertEquals(0, singleCloseDurationMs(listMode = true, fromSwipe = false, remainingFraction = 1f, motion = disabled))
        assertTrue(singleCloseDurationMs(listMode = true, fromSwipe = false, remainingFraction = 1f, motion = snappy) < singleCloseDurationMs(listMode = true, fromSwipe = false, remainingFraction = 1f, motion = balanced))
        assertTrue(singleCloseDurationMs(listMode = true, fromSwipe = false, remainingFraction = 1f, motion = balanced) < singleCloseDurationMs(listMode = true, fromSwipe = false, remainingFraction = 1f, motion = gentle))
        assertTrue(singleCloseDurationMs(listMode = false, fromSwipe = true, remainingFraction = 0.4f, motion = balanced) < singleCloseDurationMs(listMode = false, fromSwipe = true, remainingFraction = 1f, motion = balanced))

        val posStart = computeSingleCloseTransform(0f, listMode = false, collapseHeight = false, initialSwipeOffsetPx = 120f, swipeDirection = 1f, itemWidthPx = 400f, easing = LinearEasing)
        val posEnd = computeSingleCloseTransform(1f, listMode = false, collapseHeight = false, initialSwipeOffsetPx = 120f, swipeDirection = 1f, itemWidthPx = 400f, easing = LinearEasing)
        assertEquals(120f, posStart.translationXPx, 0.0001f)
        assertEquals(0.7f, posStart.alpha, 0.0001f)
        assertEquals(460f, posEnd.translationXPx, 0.0001f)
        assertEquals(0f, posEnd.alpha, 0.0001f)

        val negStart = computeSingleCloseTransform(0f, listMode = true, collapseHeight = true, initialSwipeOffsetPx = -100f, swipeDirection = -1f, itemWidthPx = 400f, easing = LinearEasing)
        val negEnd = computeSingleCloseTransform(1f, listMode = true, collapseHeight = true, initialSwipeOffsetPx = -100f, swipeDirection = -1f, itemWidthPx = 400f, easing = LinearEasing)
        assertEquals(-100f, negStart.translationXPx, 0.0001f)
        assertEquals(-400f, negEnd.translationXPx, 0.0001f)
        assertEquals(0f, negEnd.alpha, 0.0001f)

        val heightSamples = (0..10).map { computeListRowHeightFraction(it / 10f, LinearEasing) }
        assertEquals(1f, heightSamples.first(), 0.0001f)
        assertEquals(0f, heightSamples.last(), 0.0001f)
        for (i in 1..heightSamples.lastIndex) {
            assertTrue(heightSamples[i] <= heightSamples[i - 1])
        }

        assertEquals(0, expectedGridHeightPx(0, 2, 100, 10, 4, 500))
        assertEquals(108, expectedGridHeightPx(1, 2, 100, 10, 4, 500))
        assertEquals(108, expectedGridHeightPx(2, 2, 100, 10, 4, 500))
        assertEquals(218, expectedGridHeightPx(3, 2, 100, 10, 4, 500))
        assertEquals(328, expectedGridHeightPx(5, 2, 100, 10, 4, 500))
        assertEquals(300, expectedGridHeightPx(5, 2, 100, 10, 4, 300))
    }
}
