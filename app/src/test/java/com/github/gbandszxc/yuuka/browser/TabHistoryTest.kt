package com.github.gbandszxc.yuuka.browser

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TabHistoryTest {
    private class FakeWebView {
        val urls = mutableListOf<String>()
        var index = -1

        fun snapshot() = WebBackForwardSnapshot(urls.toList(), index)

        fun load(url: String): WebBackForwardSnapshot {
            while (urls.size > index + 1) urls.removeAt(urls.lastIndex)
            urls.add(url)
            index = urls.lastIndex
            return snapshot()
        }

        fun replace(url: String): WebBackForwardSnapshot {
            if (index in urls.indices) urls[index] = url else return load(url)
            return snapshot()
        }

        fun move(delta: Int): WebBackForwardSnapshot {
            index = (index + delta).coerceIn(0, urls.lastIndex)
            return snapshot()
        }
    }

    @Test
    fun homeSiteHomeSiteFormsFullDoublyLinkedHistory() {
        val a = "https://a.example/"
        val b = "https://b.example/"

        var history = TabHistory.Home
        assertTrue(history.isHome)
        assertFalse(history.canGoBack)
        assertFalse(history.canGoForward)

        history = history.push(TabHistoryEntry(a, "A")).first
        history = history.pushHome().first
        history = history.push(TabHistoryEntry(b, "B")).first

        assertEquals(listOf("", a, "", b), history.entries.map { it.url })
        assertEquals(3, history.currentIndex)
        assertTrue(history.canGoBack)
        assertFalse(history.canGoForward)

        history = assertNotNull(history.goBack())
        assertTrue(history.isHome)
        assertEquals(2, history.currentIndex)
        assertTrue(history.canGoBack)
        assertTrue(history.canGoForward)

        history = assertNotNull(history.goBack())
        assertFalse(history.isHome)
        assertEquals(a, history.url)
        assertEquals("A", history.title)
        assertEquals(1, history.currentIndex)

        history = assertNotNull(history.goBack())
        assertTrue(history.isHome)
        assertEquals(0, history.currentIndex)
        assertFalse(history.canGoBack)
        assertTrue(history.canGoForward)
        assertNull(history.goBack())

        history = assertNotNull(history.goForward())
        assertEquals(a, history.url)
        history = assertNotNull(history.goForward())
        assertTrue(history.isHome)
        assertEquals(2, history.currentIndex)
        history = assertNotNull(history.goForward())
        assertEquals(b, history.url)
        assertEquals("B", history.title)
        assertFalse(history.canGoForward)
        assertNull(history.goForward())
    }

    @Test
    fun pushingDuplicateHomeOrBranchingPreservesInvariants() {
        val a = "https://a.example/"
        val b = "https://b.example/"
        val c = "https://c.example/"

        var h = TabHistory.Home
        h = h.push(TabHistoryEntry(a, "A")).first
        h = h.pushHome().first
        h = h.push(TabHistoryEntry(b, "B")).first

        val atFirstHome = assertNotNull(h.goTo(0))
        val (afterRedundantHome, droppedHome) = atFirstHome.pushHome()
        assertEquals(0, droppedHome)
        assertEquals(atFirstHome, afterRedundantHome)
        assertTrue(afterRedundantHome.canGoForward)

        val atSecondHome = assertNotNull(h.goTo(2))
        val branched = atSecondHome.push(TabHistoryEntry(c, "C")).first
        assertEquals(listOf("", a, "", c), branched.entries.map { it.url })
        assertFalse(branched.canGoForward)

        val sameUrlUpdated = branched.push(TabHistoryEntry(c, "C2")).first
        assertEquals(listOf("", a, "", c), sameUrlUpdated.entries.map { it.url })
        assertEquals("C2", sameUrlUpdated.title)

        val cleared = sameUrlUpdated.clearHistory()
        assertEquals(listOf(c), cleared.entries.map { it.url })
        assertFalse(cleared.canGoBack)
        assertFalse(cleared.canGoForward)
    }

    @Test
    fun maxSizeTrimmingShiftsCurrentIndexAndMirrorSlots() {
        val mirror = WebHistoryMirror()
        val wv = FakeWebView()
        var h = TabHistory.Home

        val u1 = "https://1.example/"
        val u2 = "https://2.example/"
        val u3 = "https://3.example/"
        val u4 = "https://4.example/"

        fun navigate(url: String, maxSize: Int = 4) {
            val oldIndex = h.currentIndex
            val (next, dropped) = h.push(TabHistoryEntry(url), maxSize)
            h = next
            mirror.onHistoryMutated(oldIndex, dropped)
            mirror.onAppLoadUrl(h.currentIndex, url)
            h = mirror.onWebHistoryCommitted(h, wv.load(url), url, "").history
        }

        navigate(u1)
        navigate(u2)
        navigate(u3)
        assertEquals(listOf("", u1, u2, u3), h.entries.map { it.url })

        navigate(u4)
        assertEquals(listOf(u1, u2, u3, u4), h.entries.map { it.url })
        assertEquals(3, h.currentIndex)

        val backToU1 = assertNotNull(h.goTo(0))
        val action = mirror.planNavigationTo(backToU1.currentIndex, backToU1.current, wv.snapshot())
        assertEquals(WebNavigationAction.GoBackOrForward(-3, 0), action)
    }

    @Test
    fun mirrorNavigatesAcrossMultipleHomesAndSkipsOrphanSlots() {
        val a1 = "https://a.example/1"
        val a2 = "https://a.example/2"
        val b1 = "https://b.example/1"
        val b2 = "https://b.example/2"
        val c = "https://c.example/"

        val wv = FakeWebView()
        val mirror = WebHistoryMirror()
        var h = TabHistory.Home

        fun appNavigate(url: String, title: String) {
            val oldIndex = h.currentIndex
            val (next, dropped) = h.push(TabHistoryEntry(url, title))
            h = next
            mirror.onHistoryMutated(oldIndex, dropped)
            mirror.onAppLoadUrl(h.currentIndex, url)
            h = mirror.onWebHistoryCommitted(h, wv.load(url), url, title).history
        }

        fun appGoHome() {
            val oldIndex = h.currentIndex
            val (next, dropped) = h.pushHome()
            h = next
            mirror.onHistoryMutated(oldIndex, dropped)
            mirror.onShowHome()
        }

        fun inPageClick(url: String, title: String) {
            h = mirror.onWebHistoryCommitted(h, wv.load(url), url, title).history
        }

        appNavigate(a1, "A1")
        inPageClick(a2, "A2")
        appGoHome()
        appNavigate(b1, "B1")
        inPageClick(b2, "B2")

        assertEquals(listOf("", a1, a2, "", b1, b2), h.entries.map { it.url })
        assertEquals(5, h.currentIndex)

        h = assertNotNull(h.goBack())
        assertEquals(WebNavigationAction.GoBackOrForward(-1, 2), mirror.planNavigationTo(h.currentIndex, h.current, wv.snapshot()))
        h = mirror.onWebHistoryCommitted(h, wv.move(-1), b1, "").history
        assertEquals("B1", h.title)

        h = assertNotNull(h.goBack())
        assertEquals(WebNavigationAction.ShowHome, mirror.planNavigationTo(h.currentIndex, h.current, wv.snapshot()))
        mirror.onShowHome()

        h = assertNotNull(h.goForward())
        assertEquals(WebNavigationAction.RevealCurrent, mirror.planNavigationTo(h.currentIndex, h.current, wv.snapshot()))

        h = assertNotNull(h.goBack())
        assertEquals(WebNavigationAction.ShowHome, mirror.planNavigationTo(h.currentIndex, h.current, wv.snapshot()))

        appNavigate(c, "C")
        assertEquals(listOf("", a1, a2, "", c), h.entries.map { it.url })

        h = assertNotNull(h.goBack())
        assertEquals(WebNavigationAction.ShowHome, mirror.planNavigationTo(h.currentIndex, h.current, wv.snapshot()))

        h = assertNotNull(h.goBack())
        assertEquals(WebNavigationAction.GoBackOrForward(-2, 1), mirror.planNavigationTo(h.currentIndex, h.current, wv.snapshot()))
        h = mirror.onWebHistoryCommitted(h, wv.move(-2), a2, "").history
        assertEquals(a2, h.url)
        assertEquals("A2", h.title)
    }

    @Test
    fun coldRestoredHistoryLoadsUnboundEntriesAndReusesAfterward() {
        val a = "https://a.example/"
        val b = "https://b.example/"
        val wv = FakeWebView()
        val mirror = WebHistoryMirror()
        var h = TabHistory(
            entries = listOf(TabHistoryEntry.Home, TabHistoryEntry(a, "A"), TabHistoryEntry.Home, TabHistoryEntry(b, "B")),
            currentIndex = 3,
        )

        assertEquals(WebNavigationAction.LoadUrl(b), mirror.planNavigationTo(h.currentIndex, h.current, wv.snapshot()))
        h = mirror.onWebHistoryCommitted(h, wv.load(b), b, "B").history

        h = assertNotNull(h.goBack())
        assertEquals(WebNavigationAction.ShowHome, mirror.planNavigationTo(h.currentIndex, h.current, wv.snapshot()))

        h = assertNotNull(h.goBack())
        assertEquals(WebNavigationAction.LoadUrl(a), mirror.planNavigationTo(h.currentIndex, h.current, wv.snapshot()))
        h = mirror.onWebHistoryCommitted(h, wv.load(a), a, "A").history

        h = assertNotNull(h.goForward())
        assertEquals(WebNavigationAction.ShowHome, mirror.planNavigationTo(h.currentIndex, h.current, wv.snapshot()))

        h = assertNotNull(h.goForward())
        assertEquals(WebNavigationAction.GoBackOrForward(-1, 0), mirror.planNavigationTo(h.currentIndex, h.current, wv.snapshot()))
        h = mirror.onWebHistoryCommitted(h, wv.move(-1), b, "").history
        assertEquals(b, h.url)
        assertEquals("B", h.title)
    }

    @Test
    fun autonomousRedirectsPushStateAndJsHistoryStayConsistent() {
        val a = "https://a.example/"
        val aRedirect = "https://a.example/final"
        val aSpa = "https://a.example/final#section"
        val wv = FakeWebView()
        val mirror = WebHistoryMirror()
        var h = TabHistory.Home

        h = h.push(TabHistoryEntry(a, "Old")).first
        mirror.onAppLoadUrl(h.currentIndex, a)
        h = mirror.onWebHistoryCommitted(h, wv.load(a), a, "Old").history

        h = mirror.onWebHistoryCommitted(h, wv.replace(aRedirect), aRedirect, "").history
        assertEquals(listOf("", aRedirect), h.entries.map { it.url })
        assertEquals("", h.title)

        h = mirror.onWebHistoryCommitted(h, wv.load(aSpa), aSpa, "Section").history
        assertEquals(listOf("", aRedirect, aSpa), h.entries.map { it.url })

        h = mirror.onWebHistoryCommitted(h, wv.move(-1), aRedirect, "").history
        assertEquals(1, h.currentIndex)
        assertEquals(aRedirect, h.url)

        h = mirror.onWebHistoryCommitted(h, wv.move(1), aSpa, "").history
        assertEquals(2, h.currentIndex)
        assertEquals(aSpa, h.url)
    }

    @Test
    fun jsForwardDoesNotCrossHomeBoundaryToSameUrl() {
        val a = "https://a.example/"
        val wv = FakeWebView()
        val mirror = WebHistoryMirror()
        var h = TabHistory.Home

        h = h.push(TabHistoryEntry(a, "A1")).first
        mirror.onAppLoadUrl(h.currentIndex, a)
        h = mirror.onWebHistoryCommitted(h, wv.load(a), a, "A1").history

        val oldHomeIdx = h.currentIndex
        h = h.pushHome().first
        mirror.onHistoryMutated(oldHomeIdx, 0)
        mirror.onShowHome()

        h = h.push(TabHistoryEntry(a, "A2")).first
        mirror.onAppLoadUrl(h.currentIndex, a)
        h = mirror.onWebHistoryCommitted(h, wv.load(a), a, "A2").history

        h = assertNotNull(h.goTo(1))
        assertEquals(WebNavigationAction.GoBackOrForward(-1, 0), mirror.planNavigationTo(1, h.current, wv.snapshot()))
        h = mirror.onWebHistoryCommitted(h, wv.move(-1), a, "").history

        val afterJsForward = mirror.onWebHistoryCommitted(h, wv.move(1), a, "A2").history
        assertEquals(1, afterJsForward.currentIndex)
        assertFalse(afterJsForward.isHome)
    }

    @Test
    fun sameDocumentTraversalSignalsRevealAndIgnoresStaleIntermediateCallback() {
        val a1 = "https://a.example/#1"
        val a2 = "https://a.example/#2"
        val wv = FakeWebView()
        val mirror = WebHistoryMirror()
        var h = TabHistory.Home

        h = h.push(TabHistoryEntry(a1, "One")).first
        mirror.onAppLoadUrl(h.currentIndex, a1)
        h = mirror.onWebHistoryCommitted(h, wv.load(a1), a1, "One").history
        h = mirror.onWebHistoryCommitted(h, wv.load(a2), a2, "Two").history

        val oldIdx = h.currentIndex
        h = h.pushHome().first
        mirror.onHistoryMutated(oldIdx, 0)
        mirror.onShowHome()

        h = assertNotNull(h.goTo(1))
        assertEquals(WebNavigationAction.GoBackOrForward(-1, 0), mirror.planNavigationTo(1, h.current, wv.snapshot()))

        val stale = mirror.onWebHistoryCommitted(h, wv.snapshot(), a2, "")
        assertFalse(stale.revealIfHidden)
        assertTrue(mirror.hasPendingNavigation)

        val committed = mirror.onWebHistoryCommitted(h, wv.move(-1), a1, "")
        assertTrue(committed.revealIfHidden)
        assertFalse(mirror.hasPendingNavigation)
        assertEquals(a1, committed.history.url)
    }

    @Test
    fun mirrorSnapshotRestorePreservesValidSlotsAndDropsMismatchedUrls() {
        val a = "https://a.example/"
        val b = "https://b.example/"
        val wv = FakeWebView()
        val original = WebHistoryMirror()
        var h = TabHistory.Home

        h = h.push(TabHistoryEntry(a, "A")).first
        original.onAppLoadUrl(h.currentIndex, a)
        h = original.onWebHistoryCommitted(h, wv.load(a), a, "A").history
        h = h.push(TabHistoryEntry(b, "B")).first
        original.onAppLoadUrl(h.currentIndex, b)
        h = original.onWebHistoryCommitted(h, wv.load(b), b, "B").history

        val saved = original.snapshot()

        val restored = WebHistoryMirror()
        restored.restore(saved, wv.snapshot())
        assertEquals(WebNavigationAction.GoBackOrForward(-1, 0), restored.planNavigationTo(1, h.entries[1], wv.snapshot()))

        val drifted = WebHistoryMirror()
        drifted.restore(saved, WebBackForwardSnapshot(listOf("https://other.example/", b), 1))
        assertEquals(WebNavigationAction.LoadUrl(a), drifted.planNavigationTo(1, h.entries[1], WebBackForwardSnapshot(listOf("https://other.example/", b), 1)))
    }
}
