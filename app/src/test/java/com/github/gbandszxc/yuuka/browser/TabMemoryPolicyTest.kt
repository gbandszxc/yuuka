package com.github.gbandszxc.yuuka.browser

import kotlin.test.assertEquals
import org.junit.Test

class TabMemoryPolicyTest {
    private val policy = TabMemoryPolicy(5)
    private val pages = listOf("a", "b", "c", "d", "e", "f")

    @Test
    fun creatingBackgroundTabsNeverDisplacesTheActivePage() {
        val tiers = policy.plan(pages, "a")
        assertEquals(TabResidency.Active, tiers["a"])
        assertEquals(TabResidency.Sleeping, tiers["b"])
        assertEquals(TabResidency.Warm, tiers["c"])
        assertEquals(setOf("d", "e", "f"), tiers.filterValues { it == TabResidency.Hot }.keys)
        assertEquals(setOf("a", "f"), policy.plan(pages, "a", 2).filterValues { it != TabResidency.Sleeping }.keys)
    }

    @Test
    fun surfaceTrimmingPreservesActiveAndRecentPagesWithoutEvictingTheirWebViews() {
        val large = TabMemoryPolicy(16)
        val order = (1..16).map(Int::toString)
        assertEquals(order.subList(1, 9), large.pagesToDetach(order, "1"))
        assertEquals(order.take(8), large.pagesToDetach(order, "home"))
        assertEquals(emptyList(), large.pagesToDetach(order.take(8), "1"))
        assertEquals(0, large.plan(order, "1").values.count { it == TabResidency.Sleeping })
    }

    @Test
    fun homeWithoutWebViewDoesNotConsumeAResidentSlot() {
        val plan = policy.plan(pages, "home")
        assertEquals(setOf("a"), plan.filterValues { it == TabResidency.Sleeping }.keys)
        assertEquals(setOf("f"), policy.plan(pages, "home", 1).filterValues { it != TabResidency.Sleeping }.keys)
    }
}
