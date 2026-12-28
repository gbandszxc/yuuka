package com.github.gbandszxc.yuuka.browser

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopModeTest {
    private val sampleMobileUa =
        "Mozilla/5.0 (Linux; Android 15; Pixel 9 Build/AP4A.250105.002; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/134.0.6998.135 Mobile Safari/537.36"

    @Test
    fun resolveUserAgentUsesWindowsChromeForDesktop() {
        assertEquals(
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36",
            DesktopMode.resolveUserAgent(sampleMobileUa, isDesktop = true, customUa = "CustomUA/1.0"),
        )
    }

    @Test
    fun resolveUserAgentFallsBackWhenChromeVersionMissing() {
        assertEquals(
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/136.0.0.0 Safari/537.36",
            DesktopMode.resolveUserAgent("Mozilla/5.0 (Linux; Android 15)", isDesktop = true, customUa = ""),
        )
    }

    @Test
    fun resolveUserAgentCleansMobileAndHonorsCustomOnlyWhenNotDesktop() {
        assertEquals(
            "Mozilla/5.0 (Linux; Android 15; Pixel 9 Build/AP4A.250105.002) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.6998.135 Mobile Safari/537.36",
            DesktopMode.resolveUserAgent(sampleMobileUa, isDesktop = false, customUa = ""),
        )
        assertEquals(
            "CustomUA/2.0",
            DesktopMode.resolveUserAgent(sampleMobileUa, isDesktop = false, customUa = "  CustomUA/2.0  "),
        )
    }

    @Test
    fun resolveBrandVersionsReplacesWebViewAndDeduplicates() {
        val (fullVersion, brands) = DesktopMode.resolveBrandVersions(
            systemUa = sampleMobileUa,
            defaultBrands = listOf(
                DesktopMode.BrandEntry("Android WebView", "134", "134.0.6998.135"),
                DesktopMode.BrandEntry("Chromium", "134", "134.0.6998.135"),
                DesktopMode.BrandEntry("Google Chrome", "134", "134.0.6998.135"),
                DesktopMode.BrandEntry("Not:A-Brand", "24", "24.0.0.0"),
            ),
            defaultFullVersion = "134.0.6998.135",
        )
        assertEquals("134.0.6998.135", fullVersion)
        assertEquals(
            listOf(
                DesktopMode.BrandEntry("Google Chrome", "134", "134.0.6998.135"),
                DesktopMode.BrandEntry("Chromium", "134", "134.0.6998.135"),
                DesktopMode.BrandEntry("Not:A-Brand", "24", "24.0.0.0"),
            ),
            brands,
        )
    }

    @Test
    fun resolveBrandVersionsHandlesEmptyDefaultsWithNonBlankFields() {
        val (fullVersion, brands) = DesktopMode.resolveBrandVersions(
            systemUa = sampleMobileUa,
            defaultBrands = emptyList(),
            defaultFullVersion = null,
        )
        assertEquals("134.0.6998.135", fullVersion)
        assertEquals(setOf("Not)A;Brand", "Chromium", "Google Chrome"), brands.map { it.brand }.toSet())
        assertTrue(brands.all { it.brand.isNotBlank() && it.majorVersion.isNotBlank() && it.fullVersion.isNotBlank() })
    }

    @Test
    fun resolveDesktopToggleUrlRecoversRedirectedSameSiteOriginalUrl() {
        assertEquals(
            "https://www.example.com/articles/123?page=2#top",
            DesktopMode.resolveDesktopToggleUrl(
                currentUrl = "https://m.example.com/articles/123?page=2#top",
                originalUrl = "https://www.example.com/articles/123?page=2#top",
            ),
        )
        assertEquals(
            "https://zh.wikipedia.org/wiki/%E5%8A%A8%E6%BC%AB",
            DesktopMode.resolveDesktopToggleUrl(
                currentUrl = "https://zh.m.wikipedia.org/wiki/%E5%8A%A8%E6%BC%AB",
                originalUrl = "https://zh.wikipedia.org/wiki/%E5%8A%A8%E6%BC%AB",
            ),
        )
    }

    @Test
    fun resolveDesktopToggleUrlRejectsCrossSiteOriginalUrl() {
        assertNull(
            DesktopMode.resolveDesktopToggleUrl(
                currentUrl = "https://m.example.com/post/42",
                originalUrl = "https://t.co/shortlink",
            ),
        )
    }

    @Test
    fun resolveDesktopToggleUrlRewritesKnownMobileHostsPreservingEncoding() {
        assertEquals(
            "https://zh.wikipedia.org/wiki/%E5%8A%A8%E6%BC%AB#cite",
            DesktopMode.resolveDesktopToggleUrl("https://zh.m.wikipedia.org/wiki/%E5%8A%A8%E6%BC%AB#cite"),
        )
        assertEquals(
            "https://zh.moegirl.org.cn/%E9%A6%96%E9%A1%B5",
            DesktopMode.resolveDesktopToggleUrl("https://zh.m.moegirl.org.cn/%E9%A6%96%E9%A1%B5"),
        )
        assertEquals(
            "https://www.youtube.com/watch?v=abc123&t=45s#comments",
            DesktopMode.resolveDesktopToggleUrl("https://m.youtube.com/watch?v=abc123&app=m&t=45s#comments"),
        )
        assertEquals(
            "https://www.youtube.com/",
            DesktopMode.resolveDesktopToggleUrl("https://m.youtube.com/?app=m"),
        )
        assertEquals(
            "https://www.bilibili.com/video/BV1xx411c7mD?p=2",
            DesktopMode.resolveDesktopToggleUrl("https://m.bilibili.com/video/BV1xx411c7mD?p=2"),
        )
        assertEquals(
            "https://www.zhihu.com/question/12345",
            DesktopMode.resolveDesktopToggleUrl("https://m.zhihu.com/question/12345"),
        )
        assertEquals(
            "https://x.com/home",
            DesktopMode.resolveDesktopToggleUrl("https://mobile.x.com/home"),
        )
        assertEquals(
            "https://www.reddit.com/r/android/",
            DesktopMode.resolveDesktopToggleUrl("https://m.reddit.com/r/android/"),
        )
    }

    @Test
    fun resolveDesktopToggleUrlReturnsNullForDesktopAndUnknownMobileHosts() {
        assertNull(DesktopMode.resolveDesktopToggleUrl("https://share.dmhy.org/"))
        assertNull(DesktopMode.resolveDesktopToggleUrl("https://m.unknown-shop.example/item/1"))
    }
}
