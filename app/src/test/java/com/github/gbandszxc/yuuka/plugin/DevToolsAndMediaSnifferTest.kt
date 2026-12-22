package com.github.gbandszxc.yuuka.plugin

import com.github.gbandszxc.yuuka.browser.SniffedMediaKind
import com.github.gbandszxc.yuuka.ui.DevToolsPanel
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.junit.Test

class DevToolsAndMediaSnifferTest {
    @Test
    fun classifyMediaUrlDistinguishesKindsAndFiltersNoise() {
        val video = assertNotNull(MediaSnifferPlugin.classifyMediaUrl("https://cdn.example.com/movie.mp4?token=abc"))
        assertEquals(SniffedMediaKind.Video, video.first)
        assertEquals("video/mp4", video.second)

        val hls = assertNotNull(MediaSnifferPlugin.classifyMediaUrl("https://cdn.example.com/live/index.m3u8"))
        assertEquals(SniffedMediaKind.Video, hls.first)

        val audio = assertNotNull(MediaSnifferPlugin.classifyMediaUrl("https://cdn.example.com/track.flac#top"))
        assertEquals(SniffedMediaKind.Audio, audio.first)
        assertEquals("audio/flac", audio.second)

        val image = assertNotNull(MediaSnifferPlugin.classifyMediaUrl("https://cdn.example.com/cover.webp?w=800"))
        assertEquals(SniffedMediaKind.Image, image.first)
        assertEquals("image/webp", image.second)

        assertNull(MediaSnifferPlugin.classifyMediaUrl("https://cdn.example.com/seg_001.ts"))
        assertNull(MediaSnifferPlugin.classifyMediaUrl("https://example.com/favicon.png"))
        assertNull(MediaSnifferPlugin.classifyMediaUrl("https://example.com/tracker/1x1.gif"))
        assertNull(MediaSnifferPlugin.classifyMediaUrl("https://example.com/page.html"))
        assertNull(MediaSnifferPlugin.classifyMediaUrl("https://example.com/app.js"))
    }

    @Test
    fun mediaFormatRequiresAKnownExtensionOrConcreteMimeType() {
        val image = SniffedMediaKind.Image
        val url = "https://cdn.example.com/media/123"
        assertEquals("jpg", MediaSnifferPlugin.mediaExtension("$url?format=jpg&name=small", "image/*", image))
        assertEquals("png", MediaSnifferPlugin.mediaExtension("$url.PNG?size=400", "image/*", image))
        assertEquals("webp", MediaSnifferPlugin.mediaExtension(url, "image/webp; quality=90", image))
        assertEquals("png", MediaSnifferPlugin.mediaExtension("data:image/png;base64,AAAA", "image/*", image))
        assertNull(MediaSnifferPlugin.mediaExtension("$url.php?format=auto", "image/*", image))
        assertNull(MediaSnifferPlugin.mediaExtension(url, "audio/*", SniffedMediaKind.Audio))
        assertNull(MediaSnifferPlugin.mediaExtension("$url?format=jpg", "video/*", SniffedMediaKind.Video))
    }

    @Test
    fun inferResourceTypeUsesExtensionAndAcceptFallback() {
        assertEquals("doc", DevToolsPlugin.inferResourceType("https://example.com/index", null, true))
        assertEquals("js", DevToolsPlugin.inferResourceType("https://example.com/main.mjs?v=1", null, false))
        assertEquals("css", DevToolsPlugin.inferResourceType("https://example.com/style.css", null, false))
        assertEquals("img", DevToolsPlugin.inferResourceType("https://example.com/photo.avif", null, false))
        assertEquals("media", DevToolsPlugin.inferResourceType("https://example.com/clip.webm", null, false))
        assertEquals("font", DevToolsPlugin.inferResourceType("https://example.com/ui.woff2", null, false))
        assertEquals("img", DevToolsPlugin.inferResourceType("https://example.com/avatar?id=1", "image/webp,*/*", false))
        assertEquals("other", DevToolsPlugin.inferResourceType("https://example.com/api/data", "application/json", false))
    }

    @Test
    fun devToolsOnlyOffersWebDebuggingPanels() {
        assertEquals(
            listOf(
                DevToolsPanel.Ai,
                DevToolsPanel.Console,
                DevToolsPanel.Elements,
                DevToolsPanel.Network,
                DevToolsPanel.Storage,
            ),
            DevToolsPanel.entries,
        )
    }
}
