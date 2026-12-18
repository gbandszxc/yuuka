package com.github.gbandszxc.yuuka.userscript

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

class UserscriptMetadataParserTest {
    @Test
    fun scriptSourcesOpenDescriptionsWithoutExecutingInstallLinks() {
        val meta = UserscriptMetadata("id", "name", downloadUrl = "https://update.greasyfork.org/scripts/568598/123/foo.user.js?q=1")
        assertEquals("https://greasyfork.org/zh-CN/scripts/568598", meta.introductionUrl())
        assertEquals("https://github.com/org/repo", meta.copy(
            downloadUrl = "https://raw.githubusercontent.com/org/repo/refs/heads/main/foo.user.js",
        ).introductionUrl())
        assertNull(meta.copy(downloadUrl = "https://github.com.invalid/org/repo/a.user.js", homepageUrl = "javascript:alert(1)").introductionUrl())
    }

    @Test
    fun parsesWeiboImageDownloaderMetadataVerbatim() {
        val header = """
            // ==UserScript==
            // @name         Weibo Image Downloader
            // @name:zh-CN   微博图片下载器
            // @namespace    https://github.com/yiken/weibo-image-downloader
            // @version      2.14.0
            // @description  Download images and videos from Weibo posts
            // @author       yiken
            // @match        *://weibo.com/*
            // @match        *://*.weibo.com/*
            // @match        https://weibo.cn/*
            // @connect      wx1.sinaimg.cn
            // @connect      wx2.sinaimg.cn
            // @connect      *.sinaimg.cn
            // @grant        GM_download
            // @grant        GM_xmlhttpRequest
            // @grant        GM_registerMenuCommand
            // @grant        GM_getValue
            // @grant        GM_setValue
            // @updateURL    https://update.greasyfork.org/scripts/568598/weibo-image-downloader.meta.js
            // @downloadURL  https://update.greasyfork.org/scripts/568598/weibo-image-downloader.user.js
            // @run-at       document-end
            // ==/UserScript==
            (function() { console.log("weibo"); })();
        """.trimIndent()

        val meta = UserscriptMetadataParser.parse(header)
        assertNotNull(meta)
        assertEquals("Weibo Image Downloader", meta.name)
        assertEquals("微博图片下载器", meta.localizedNames["zh-CN"])
        assertEquals("微博图片下载器", meta.displayName("zh-CN"))
        assertEquals("Weibo Image Downloader", meta.displayName("fr-FR"))
        assertEquals("https://github.com/yiken/weibo-image-downloader", meta.namespace)
        assertEquals("2.14.0", meta.version)
        assertEquals("yiken", meta.author)
        assertEquals(listOf("*://weibo.com/*", "*://*.weibo.com/*", "https://weibo.cn/*"), meta.matches)
        assertEquals(listOf("wx1.sinaimg.cn", "wx2.sinaimg.cn", "*.sinaimg.cn"), meta.connects)
        assertEquals(
            listOf("GM_download", "GM_xmlhttpRequest", "GM_registerMenuCommand", "GM_getValue", "GM_setValue"),
            meta.grants,
        )
        assertEquals(
            "https://update.greasyfork.org/scripts/568598/weibo-image-downloader.meta.js",
            meta.updateUrl,
        )
        assertEquals(
            "https://update.greasyfork.org/scripts/568598/weibo-image-downloader.user.js",
            meta.downloadUrl,
        )
        assertEquals(UserscriptRunAt.DocumentEnd, meta.runAt)
        assertFalse(meta.noFrames)
        assertTrue(meta.metaHeaderText.startsWith("// ==UserScript=="))
        assertTrue(meta.metaHeaderText.endsWith("// ==/UserScript=="))
    }

    @Test
    fun handlesBomCrlfTabsResourcesAndNoframes() {
        val raw = "\uFEFF" +
            "// ==UserScript==\r\n" +
            "// @name\t\tTest Script\r\n" +
            "// @namespace\thttps://yuuka.test\r\n" +
            "// @version\t1.0.0\r\n" +
            "// @icon64\thttps://yuuka.test/icon64.png\r\n" +
            "// @homepage\thttps://yuuka.test/home\r\n" +
            "// @supportURL\thttps://yuuka.test/issues\r\n" +
            "// @resource\tmainCss\t\thttps://cdn.example.com/app.css\r\n" +
            "// @resource\tlogoImg   https://cdn.example.com/logo.png\r\n" +
            "// @require\thttps://cdn.example.com/lib.js\r\n" +
            "// @run-at\tdocument-start\r\n" +
            "// @noframes\r\n" +
            "// ==/UserScript==\r\n"

        val meta = UserscriptMetadataParser.parse(raw)
        assertNotNull(meta)
        assertEquals("Test Script", meta.name)
        assertEquals("https://yuuka.test/icon64.png", meta.iconUrl)
        assertEquals("https://yuuka.test/home", meta.homepageUrl)
        assertEquals("https://yuuka.test/issues", meta.supportUrl)
        assertEquals(
            listOf(
                UserscriptResourceSpec("mainCss", "https://cdn.example.com/app.css"),
                UserscriptResourceSpec("logoImg", "https://cdn.example.com/logo.png"),
            ),
            meta.resources,
        )
        assertEquals(listOf("https://cdn.example.com/lib.js"), meta.requires)
        assertEquals(UserscriptRunAt.DocumentStart, meta.runAt)
        assertTrue(meta.noFrames)
    }

    @Test
    fun returnsNullWithoutValidHeaderAndComputesDeterministicId() {
        assertNull(UserscriptMetadataParser.parse("console.log('not a userscript');"))
        assertNull(UserscriptMetadataParser.parse("// ==UserScript==\n// @name MissingEnd"))

        val idA1 = UserscriptMetadataParser.computeId("https://ns.a", "My Script")
        val idA2 = UserscriptMetadataParser.computeId("https://ns.a", "My Script")
        val idB = UserscriptMetadataParser.computeId("https://ns.b", "My Script")
        assertEquals(idA1, idA2)
        assertNotEquals(idA1, idB)
    }

    @Test
    fun comparesTampermonkeyAndSemanticVersionsAccurately() {
        assertEquals(0, UserscriptMetadataParser.compareVersions("1.2", "1.2.0"))
        assertEquals(0, UserscriptMetadataParser.compareVersions("v2.0.1", "2.0.1"))
        assertTrue(UserscriptMetadataParser.compareVersions("1.10.0", "1.2.9") > 0)
        assertTrue(UserscriptMetadataParser.compareVersions("2.0", "1.99.99") > 0)
        assertTrue(UserscriptMetadataParser.compareVersions("1.0.0-alpha", "1.0.0-alpha.1") < 0)
        assertTrue(UserscriptMetadataParser.compareVersions("1.0.0-alpha.1", "1.0.0-beta") < 0)
        assertTrue(UserscriptMetadataParser.compareVersions("1.0.0-beta", "1.0.0-rc.1") < 0)
        assertTrue(UserscriptMetadataParser.compareVersions("1.0.0-rc.1", "1.0.0") < 0)
        assertTrue(UserscriptMetadataParser.compareVersions("0.5.0-alpha2", "0.5.0-alpha10") < 0)
        assertTrue(UserscriptMetadataParser.compareVersions("2026.12.17", "2026.12.9") > 0)
    }
}
