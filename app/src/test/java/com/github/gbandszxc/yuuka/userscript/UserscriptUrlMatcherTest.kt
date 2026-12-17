package com.github.gbandszxc.yuuka.userscript

import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class UserscriptUrlMatcherTest {
    private fun scriptWith(
        matches: List<String> = emptyList(),
        includes: List<String> = emptyList(),
        excludes: List<String> = emptyList(),
        excludeMatches: List<String> = emptyList(),
    ) = UserscriptMetadata(
        id = "test-script",
        name = "Test",
        matches = matches,
        includes = includes,
        excludes = excludes,
        excludeMatches = excludeMatches,
    )

    @Test
    fun matchesWeiboSubdomainsAndRejectsLookalikeHosts() {
        val meta = scriptWith(matches = listOf("*://*.weibo.com/*", "https://x.com/*"))

        assertTrue(UserscriptUrlMatcher.matches(meta, "https://weibo.com/"))
        assertTrue(UserscriptUrlMatcher.matches(meta, "https://weibo.com"))
        assertTrue(UserscriptUrlMatcher.matches(meta, "http://m.weibo.com/u/123456?tab=home"))
        assertTrue(UserscriptUrlMatcher.matches(meta, "https://d.weibo.com/102803#/hot"))
        assertTrue(UserscriptUrlMatcher.matches(meta, "https://x.com/home"))
        assertTrue(UserscriptUrlMatcher.matches(meta, "https://x.com/i/bookmarks?lang=en"))

        assertFalse(UserscriptUrlMatcher.matches(meta, "https://fakeweibo.com/"))
        assertFalse(UserscriptUrlMatcher.matches(meta, "https://evil.com/?redirect=https://weibo.com/"))
        assertFalse(UserscriptUrlMatcher.matches(meta, "http://x.com/home"))
        assertFalse(UserscriptUrlMatcher.matches(meta, "https://x.com.attacker.net/home"))
    }

    @Test
    fun matchesAllUrlsAndPortsAndSpaHashes() {
        val allUrls = scriptWith(matches = listOf("<all_urls>"))
        assertTrue(UserscriptUrlMatcher.matches(allUrls, "https://weibo.com/u/1"))
        assertTrue(UserscriptUrlMatcher.matches(allUrls, "http://localhost:8080/api"))
        assertTrue(UserscriptUrlMatcher.matches(allUrls, "file:///sdcard/Download/test.html"))
        assertFalse(UserscriptUrlMatcher.matches(allUrls, "about:blank"))
        assertFalse(UserscriptUrlMatcher.matches(allUrls, "javascript:void(0)"))

        val portSpecific = scriptWith(matches = listOf("http://localhost:3000/*"))
        assertTrue(UserscriptUrlMatcher.matches(portSpecific, "http://localhost:3000/app"))
        assertFalse(UserscriptUrlMatcher.matches(portSpecific, "http://localhost:8080/app"))

        val portAny = scriptWith(matches = listOf("*://localhost/*"))
        assertTrue(UserscriptUrlMatcher.matches(portAny, "http://localhost:3000/app"))
        assertTrue(UserscriptUrlMatcher.matches(portAny, "https://localhost/app"))

        val spaRoute = scriptWith(
            matches = listOf("https://weibo.com/u/*"),
            includes = listOf("https://weibo.com/#/settings*"),
        )
        assertTrue(UserscriptUrlMatcher.matches(spaRoute, "https://weibo.com/u/12345#photos"))
        assertTrue(UserscriptUrlMatcher.matches(spaRoute, "https://weibo.com/#/settings/profile"))
    }

    @Test
    fun supportsTldMagicAndRegexLiteralsInIncludes() {
        val tldScript = scriptWith(includes = listOf("https://www.google.tld/search*"))
        assertTrue(UserscriptUrlMatcher.matches(tldScript, "https://www.google.com/search?q=yuuka"))
        assertTrue(UserscriptUrlMatcher.matches(tldScript, "https://www.google.co.jp/search?q=yuuka"))
        assertTrue(UserscriptUrlMatcher.matches(tldScript, "https://www.google.com.cn/search?q=yuuka"))
        assertFalse(UserscriptUrlMatcher.matches(tldScript, "https://www.google.com.evil.com/search?q=yuuka"))
        assertFalse(UserscriptUrlMatcher.matches(tldScript, "https://www.google.invalidfake/search?q=yuuka"))

        val regexScript = scriptWith(
            includes = listOf("/^https?:\\/\\/(?:m\\.)?weibo\\.(?:com|cn)\\/\\d+/i"),
        )
        assertTrue(UserscriptUrlMatcher.matches(regexScript, "https://weibo.com/123456"))
        assertTrue(UserscriptUrlMatcher.matches(regexScript, "HTTP://M.WEIBO.CN/98765"))
        assertFalse(UserscriptUrlMatcher.matches(regexScript, "https://weibo.com/login"))
    }

    @Test
    fun excludesAndExcludeMatchesOverrideMatchesAndIncludes() {
        val meta = scriptWith(
            matches = listOf("*://*.weibo.com/*", "https://x.com/*"),
            includes = listOf("*://weibo.cn/*"),
            excludes = listOf("*://weibo.com/login*", "/\\/settings\\//"),
            excludeMatches = listOf("https://x.com/i/flow/*"),
        )

        assertTrue(UserscriptUrlMatcher.matches(meta, "https://weibo.com/123456"))
        assertFalse(UserscriptUrlMatcher.matches(meta, "https://weibo.com/login.php"))
        assertFalse(UserscriptUrlMatcher.matches(meta, "https://weibo.com/settings/privacy"))
        assertFalse(UserscriptUrlMatcher.matches(meta, "https://x.com/i/flow/login"))
        assertTrue(UserscriptUrlMatcher.matches(meta, "https://x.com/Yuuka/status/1"))
    }

    @Test
    fun defaultsToMatchingWebPagesWhenNoMatchOrIncludeDeclared() {
        val defaultScript = scriptWith(excludes = listOf("https://blocked.example.com/*"))
        assertTrue(UserscriptUrlMatcher.matches(defaultScript, "https://example.com/page"))
        assertFalse(UserscriptUrlMatcher.matches(defaultScript, "https://blocked.example.com/page"))
        assertFalse(UserscriptUrlMatcher.matches(defaultScript, "about:blank"))
    }
}
