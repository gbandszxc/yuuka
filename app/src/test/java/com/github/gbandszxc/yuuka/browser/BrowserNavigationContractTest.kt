package com.github.gbandszxc.yuuka.browser

import java.io.File
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class BrowserNavigationContractTest {
    @Test
    fun homeNavigationHidesThePreviousPageBeforeUpdatingHomeState() {
        val source = browserTabManagerSource()
        val home = source.substringAfter("fun goHome").substringBefore("fun reload")
        val hidden = home.indexOf("view?.visibility = View.INVISIBLE")
        val stateUpdate = home.indexOf("updateTab(tabId)")

        assertTrue(hidden >= 0)
        assertTrue(stateUpdate > hidden)
    }

    @Test
    fun navigationKeepsThePreviousPageHiddenUntilTheNewPageCommits() {
        val source = browserTabManagerSource()
        val navigate = source.substringAfter("fun navigate").substringBefore("fun openUrlInActiveOrNewTab")
        val hidden = navigate.indexOf("view.visibility = View.INVISIBLE")
        val load = navigate.indexOf("view.loadUrl(targetUrl)")
        val started = source.substringAfter("override fun onPageStarted").substringBefore("override fun onPageCommitVisible")
        val committed = source.substringAfter("override fun onPageCommitVisible").substringBefore("override fun onPageFinished")

        assertTrue(hidden >= 0)
        assertTrue(load > hidden)
        assertFalse(started.contains("view.visibility = View.VISIBLE"))
        assertTrue(committed.contains("view.visibility = View.VISIBLE"))
    }

    @Test
    fun explicitHomeIsARecoverableNavigationEntry() {
        val source = browserTabManagerSource()
        val home = source.substringAfter("fun goHome").substringBefore("fun reload")
        val back = source.substringAfter("fun goBack").substringBefore("fun goForward")
        val forward = source.substringAfter("fun goForward").substringBefore("fun toggleDesktopUa")
        val activity = sequenceOf(
            File("src/main/java/com/github/gbandszxc/yuuka/MainActivity.kt"),
            File("app/src/main/java/com/github/gbandszxc/yuuka/MainActivity.kt"),
        ).firstOrNull(File::isFile)?.readText() ?: error("MainActivity.kt not found")

        assertTrue(home.contains("addToBackStack"))
        assertTrue(home.contains("homeEntries[tabId]"))
        assertTrue(back.contains("if (tab.isHome)"))
        assertTrue(back.contains("restoreHomePage(tabId)"))
        assertTrue(back.contains("showRootHome(tabId)"))
        assertTrue(forward.contains("hasHomeForwardTarget"))
        assertTrue(forward.contains("restoreHomePage(tabId)"))
        assertTrue(activity.contains("goHome(tab.id, addToBackStack = true)"))
    }

    @Test
    fun hiddenWebViewsRemainRestorableAfterEnteringHome() {
        val source = browserTabManagerSource()
        val pooled = source.substringAfter("private data class PooledWebView").substringBefore("private data class ClosedTabEntry")

        assertFalse(pooled.contains("webView.visibility == View.INVISIBLE"))
    }

    @Test
    fun browserControlsExposeVirtualHomeHistory() {
        val source = sequenceOf(
            File("src/main/java/com/github/gbandszxc/yuuka/ui/browser/BrowserWorkspace.kt"),
            File("app/src/main/java/com/github/gbandszxc/yuuka/ui/browser/BrowserWorkspace.kt"),
        ).firstOrNull(File::isFile)?.readText() ?: error("BrowserWorkspace.kt not found")

        assertTrue(source.contains("tab.hasHomeBackTarget"))
        assertTrue(source.contains("tab.hasHomeForwardTarget"))
        assertTrue(source.contains("return tab.canGoForward || tab.hasHomeForwardTarget"))
        assertTrue(source.contains("state.hasForwardTarget()"))
    }

    private fun browserTabManagerSource(): String = sequenceOf(
        File("src/main/java/com/github/gbandszxc/yuuka/browser/BrowserTabManager.kt"),
        File("app/src/main/java/com/github/gbandszxc/yuuka/browser/BrowserTabManager.kt"),
    ).firstOrNull(File::isFile)?.readText()
        ?: error("BrowserTabManager.kt not found")
}
