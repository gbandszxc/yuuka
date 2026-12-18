package com.github.gbandszxc.yuuka.browser

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SiteDataTest {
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
}
