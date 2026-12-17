package com.github.gbandszxc.yuuka.data.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GitHubReleasesTest {
    private val releases = "/gbandszxc/yuuka/releases"

    @Test
    fun selectsHighestCompatibleVersionAcrossPagesWithNumericOrdering() {
        val pages = mapOf(
            releases to """
                ${fragment("0.1.0")}
                ${fragment("0.11.0")}
                ${fragment("0.20.0-rc.1")}
                <a class="next_page" rel="next" href="$releases?page=2">Next</a>
            """.trimIndent(),
            "$releases?page=2" to fragment("0.10.0"),
            "$releases/expanded_assets/0.11.0" to asset("0.11.0", "x86_64"),
            "$releases/expanded_assets/0.10.0" to
                asset("0.10.0", "universal") + asset("0.10.0", "arm64-v8a"),
        )

        assertEquals(
            ReleaseApk("0.10.0", "arm64-v8a"),
            findNewerRelease("0.1.0", "arm64-v8a", pages::getValue),
        )
        assertEquals(
            ReleaseApk("0.10.0", "universal"),
            findNewerRelease("0.1.0", "armeabi-v7a", pages::getValue),
        )
    }

    @Test
    fun supportsVPrefixedReleaseTags() {
        val pages = mapOf(
            releases to fragment("v0.2.0"),
            "$releases/expanded_assets/v0.2.0" to asset("0.2.0", "arm64-v8a", tag = "v0.2.0"),
        )

        assertEquals(
            ReleaseApk(version = "0.2.0", abi = "arm64-v8a", tag = "v0.2.0"),
            findNewerRelease("0.1.0", "arm64-v8a", pages::getValue),
        )
    }

    @Test
    fun ignoresCurrentAndOlderVersionsWithoutReadingTheirAssets() {
        assertNull(
            findNewerRelease("0.10.0-debug", "x86_64") { path ->
                assertEquals(releases, path)
                fragment("0.10.0") + fragment("0.9.9")
            },
        )
    }

    @Test
    fun returnsNullWhenRepositoryHasNoPublishedReleasesYet() {
        val emptyReleasesHtml = """
            <div hidden id="release_page_title">Releases · gbandszxc/yuuka</div>
            <div class="blankslate mx-auto"></div>
        """.trimIndent()

        assertNull(findNewerRelease("0.1.0-debug", "arm64-v8a") { emptyReleasesHtml })
    }

    private fun fragment(tag: String) =
        """<include-fragment loading="lazy" src="https://github.com$releases/expanded_assets/$tag"></include-fragment>"""

    private fun asset(version: String, abi: String, tag: String = version) =
        """<a href="$releases/download/$tag/Yuuka-$version-release-$abi.apk">APK</a>"""
}
