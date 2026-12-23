package com.github.gbandszxc.yuuka.browser

import com.github.gbandszxc.yuuka.data.repository.ClearDataSelection
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SiteDataTest {
    @Test
    fun onlyTheCompleteWebSelectionCanClearARegistrableDomain() {
        val page = "https://login.shop.example.co.uk/account".toHttpUrl()
        for (mask in 0..7) {
            val selection = ClearDataSelection(
                clearCache = mask and 1 != 0,
                clearCookies = mask and 2 != 0,
                clearSiteStorage = mask and 4 != 0,
            )
            assertEquals(if (mask == 7) "example.co.uk" else null, selection.fullSiteDomain(page, true))
            assertEquals(null, selection.fullSiteDomain(page, false))
        }
    }

    @Test
    fun legacyCookieExpiryStaysWithinTheRegistrableDomainAndMatchingPaths() {
        val url = "https://login.shop.example.co.uk/account/settings?key=secret".toHttpUrl()
        val entries = legacyCookieDeletions(url, "sid=private; sid=duplicate; theme=dark")
        assertEquals(setOf("sid", "theme"), entries.map { it.substringBefore('=') }.toSet())
        assertEquals(setOf("", "login.shop.example.co.uk", "shop.example.co.uk", "example.co.uk"),
            entries.map { it.substringAfter("Domain=", "").substringBefore(';') }.toSet())
        assertEquals(setOf("/", "/account", "/account/", "/account/settings"),
            entries.map { it.substringAfter("Path=").substringBefore(';') }.toSet())
        assertTrue(entries.all { "=; Max-Age=0;" in it && "; Secure; HttpOnly" in it })
    }

    @Test
    fun aiCacheSelectionCountsAsSelectedWithoutEnablingFullSiteDomainClear() {
        val selection = ClearDataSelection(clearHistory = false, clearCache = false, clearAiCache = true)
        assertTrue(selection.hasAnySelected)
        assertEquals(false, selection.clearsAllSiteContent)
        assertEquals(null, selection.fullSiteDomain("https://login.shop.example.co.uk/account".toHttpUrl(), true))
    }
}
