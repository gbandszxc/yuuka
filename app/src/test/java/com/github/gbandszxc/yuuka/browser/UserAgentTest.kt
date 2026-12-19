package com.github.gbandszxc.yuuka.browser

import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class UserAgentTest {
    @Test
    fun privateNetworkPagesPreferDesktopUserAgent() {
        assertTrue(prefersDesktopUserAgent("http://192.168.31.233:2345/webman/"))
        assertTrue(prefersDesktopUserAgent("http://nas.local/"))
        assertFalse(prefersDesktopUserAgent("https://example.com/"))
    }
}
