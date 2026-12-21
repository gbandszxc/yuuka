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
    fun hiddenWebViewsRemainRestorableAfterEnteringHome() {
        val source = browserTabManagerSource()
        val pooled = source.substringAfter("private data class PooledWebView").substringBefore("private data class ClosedTabEntry")

        assertFalse(pooled.contains("webView.visibility == View.INVISIBLE"))
    }

    private fun browserTabManagerSource(): String = sequenceOf(
        File("src/main/java/com/github/gbandszxc/yuuka/browser/BrowserTabManager.kt"),
        File("app/src/main/java/com/github/gbandszxc/yuuka/browser/BrowserTabManager.kt"),
    ).firstOrNull(File::isFile)?.readText()
        ?: error("BrowserTabManager.kt not found")
}
