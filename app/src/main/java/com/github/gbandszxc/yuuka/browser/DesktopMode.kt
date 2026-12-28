package com.github.gbandszxc.yuuka.browser

import androidx.webkit.UserAgentMetadata
import java.net.URI
import java.util.Locale

internal object DesktopMode {
    const val DESKTOP_VIEWPORT_WIDTH = 1280
    private const val FALLBACK_CHROME_MAJOR = "136"
    private val CHROME_MAJOR = Regex("Chrome/([0-9]+)")
    private val CHROME_VERSION = Regex("Chrome/([0-9]+(?:\\.[0-9]+){1,3})")
    private val LEADING_SITE_PREFIX = Regex("^(?:www|m|mobile|wap|touch)\\.")

    private val MEDIAWIKI_MOBILE_SUFFIXES = listOf(
        ".m.wikipedia.org",
        ".m.wiktionary.org",
        ".m.wikisource.org",
        ".m.wikibooks.org",
        ".m.wikinews.org",
        ".m.wikiquote.org",
        ".m.wikiversity.org",
        ".m.moegirl.org.cn",
    )

    private val DIRECT_MOBILE_HOSTS = mapOf(
        "m.youtube.com" to "www.youtube.com",
        "m.bilibili.com" to "www.bilibili.com",
        "m.zhihu.com" to "www.zhihu.com",
        "m.github.com" to "github.com",
        "mobile.twitter.com" to "x.com",
        "mobile.x.com" to "x.com",
        "m.reddit.com" to "www.reddit.com",
        "m.imdb.com" to "www.imdb.com",
        "m.twitch.tv" to "www.twitch.tv",
    )

    data class BrandEntry(
        val brand: String,
        val majorVersion: String,
        val fullVersion: String,
    )

    fun resolveUserAgent(systemUa: String, isDesktop: Boolean, customUa: String): String = when {
        isDesktop -> {
            val major = CHROME_MAJOR.find(systemUa)?.groupValues?.get(1) ?: FALLBACK_CHROME_MAJOR
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$major.0.0.0 Safari/537.36"
        }
        customUa.isNotBlank() -> customUa.trim()
        else -> systemUa.replace("; wv)", ")").replace(" Version/4.0", "")
    }

    fun resolveBrandVersions(
        systemUa: String,
        defaultBrands: List<BrandEntry>,
        defaultFullVersion: String?,
    ): Pair<String, List<BrandEntry>> {
        val major = CHROME_MAJOR.find(systemUa)?.groupValues?.get(1) ?: FALLBACK_CHROME_MAJOR
        val fullVersion = defaultFullVersion?.trim()?.takeIf { it.isNotEmpty() }
            ?: CHROME_VERSION.find(systemUa)?.groupValues?.get(1)
            ?: "$major.0.0.0"

        val result = mutableListOf<BrandEntry>()
        val seen = mutableSetOf<String>()
        for (entry in defaultBrands) {
            val rawBrand = entry.brand.trim()
            if (rawBrand.isEmpty()) continue
            val normalizedBrand = if (rawBrand.equals("Android WebView", ignoreCase = true)) {
                "Google Chrome"
            } else {
                rawBrand
            }
            val key = normalizedBrand.lowercase(Locale.US)
            if (!seen.add(key)) continue
            result += BrandEntry(
                brand = normalizedBrand,
                majorVersion = entry.majorVersion.trim().ifEmpty { major },
                fullVersion = entry.fullVersion.trim().ifEmpty { fullVersion },
            )
        }

        val hasOtherBrand = result.any {
            val key = it.brand.lowercase(Locale.US)
            key != "chromium" && key != "google chrome"
        }
        if (!hasOtherBrand) {
            result += BrandEntry("Not)A;Brand", "99", "99.0.0.0")
            seen += "not)a;brand"
        }
        if (seen.add("chromium")) {
            result += BrandEntry("Chromium", major, fullVersion)
        }
        if (seen.add("google chrome")) {
            result += BrandEntry("Google Chrome", major, fullVersion)
        }
        return fullVersion to result
    }

    // AndroidX UserAgentMetadata.BrandVersion.Builder rejects blank brand, major, or full version.
    fun buildDesktopMetadata(
        systemUa: String,
        defaultMetadata: UserAgentMetadata?,
    ): UserAgentMetadata {
        val defaultBrands = defaultMetadata?.brandVersionList.orEmpty().map {
            BrandEntry(
                brand = it.brand.orEmpty(),
                majorVersion = it.majorVersion.orEmpty(),
                fullVersion = it.fullVersion.orEmpty(),
            )
        }
        val (fullVersion, brands) = resolveBrandVersions(
            systemUa = systemUa,
            defaultBrands = defaultBrands,
            defaultFullVersion = defaultMetadata?.fullVersion,
        )
        val brandVersions = brands.map {
            UserAgentMetadata.BrandVersion.Builder()
                .setBrand(it.brand)
                .setMajorVersion(it.majorVersion)
                .setFullVersion(it.fullVersion)
                .build()
        }
        return UserAgentMetadata.Builder()
            .setBrandVersionList(brandVersions)
            .setFullVersion(fullVersion)
            .setPlatform("Windows")
            .setPlatformVersion("10.0.0")
            .setArchitecture("x86")
            .setModel("")
            .setMobile(false)
            .setBitness(64)
            .setWow64(false)
            .build()
    }

    fun resolveDesktopToggleUrl(currentUrl: String, originalUrl: String = ""): String? {
        val current = parseHttpUri(currentUrl) ?: return null
        val currentHost = current.host.lowercase(Locale.US)

        if (originalUrl.isNotEmpty() && originalUrl != currentUrl) {
            val original = parseHttpUri(originalUrl)
            if (original != null) {
                val originalHost = original.host.lowercase(Locale.US)
                if (isMobileHost(currentHost) &&
                    !isMobileHost(originalHost) &&
                    canonicalSiteKey(currentHost) == canonicalSiteKey(originalHost)
                ) {
                    return originalUrl
                }
            }
        }

        val targetHost = resolveDirectDesktopHost(currentHost) ?: return null
        val nextQuery = if (currentHost == "m.youtube.com") {
            stripMobileAppQuery(current.rawQuery)
        } else {
            current.rawQuery
        }
        return buildUrl(
            scheme = current.scheme.lowercase(Locale.US),
            rawUserInfo = current.rawUserInfo,
            host = targetHost,
            port = current.port,
            rawPath = current.rawPath,
            rawQuery = nextQuery,
            rawFragment = current.rawFragment,
        )
    }

    private fun parseHttpUri(url: String): URI? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrBlank()) return null
        return uri
    }

    private fun isMobileHost(host: String): Boolean =
        host.startsWith("m.") ||
            host.startsWith("mobile.") ||
            host.startsWith("wap.") ||
            host.startsWith("touch.") ||
            host.contains(".m.")

    private fun canonicalSiteKey(host: String): String =
        host.replace(LEADING_SITE_PREFIX, "").replace(".m.", ".")

    private fun resolveDirectDesktopHost(host: String): String? {
        DIRECT_MOBILE_HOSTS[host]?.let { return it }
        if (MEDIAWIKI_MOBILE_SUFFIXES.any { host.endsWith(it) }) {
            val replaced = host.replaceFirst(".m.", ".")
            if (replaced != host) return replaced
        }
        return null
    }

    private fun stripMobileAppQuery(rawQuery: String?): String? {
        if (rawQuery.isNullOrEmpty()) return rawQuery
        val kept = rawQuery.split('&').filterNot { it.equals("app=m", ignoreCase = true) }
        return kept.takeIf { it.isNotEmpty() }?.joinToString("&")
    }

    private fun buildUrl(
        scheme: String,
        rawUserInfo: String?,
        host: String,
        port: Int,
        rawPath: String?,
        rawQuery: String?,
        rawFragment: String?,
    ): String = buildString {
        append(scheme).append("://")
        if (!rawUserInfo.isNullOrEmpty()) append(rawUserInfo).append('@')
        append(if (':' in host && !host.startsWith('[')) "[$host]" else host)
        if (port != -1) append(':').append(port)
        if (!rawPath.isNullOrEmpty()) append(rawPath)
        if (!rawQuery.isNullOrEmpty()) append('?').append(rawQuery)
        if (!rawFragment.isNullOrEmpty()) append('#').append(rawFragment)
    }

    val DOCUMENT_START_SCRIPT: String = """
        (() => {
            if (window.__yuukaDesktopInstalled) return;
            window.__yuukaDesktopInstalled = true;
            try {
                Object.defineProperty(Navigator.prototype, 'platform', {
                    configurable: true,
                    enumerable: true,
                    get: () => 'Win32',
                });
            } catch (e) {}
            [
                ['width', 1920],
                ['availWidth', 1920],
                ['height', 1080],
                ['availHeight', 1040],
            ].forEach(([key, minVal]) => {
                try {
                    const desc = Object.getOwnPropertyDescriptor(Screen.prototype, key);
                    if (desc && typeof desc.get === 'function' && desc.configurable !== false) {
                        const orig = desc.get;
                        Object.defineProperty(Screen.prototype, key, {
                            configurable: true,
                            enumerable: desc.enumerable,
                            get: function() {
                                const val = orig.call(this);
                                return val >= minVal ? val : minVal;
                            },
                        });
                    }
                } catch (e) {}
            });
            if (window !== window.top) return;
            const MIN_WIDTH = $DESKTOP_VIEWPORT_WIDTH;
            const widthRe = /(?:^|[,\s;])width\s*=\s*(\d+)/gi;
            const enforce = () => {
                const metas = document.querySelectorAll('meta[name="viewport" i]');
                if (metas.length > 0) {
                    let bestWidth = MIN_WIDTH;
                    for (let i = 0; i < metas.length; i++) {
                        const content = metas[i].getAttribute('content') || '';
                        widthRe.lastIndex = 0;
                        let match;
                        while ((match = widthRe.exec(content)) !== null) {
                            const parsed = parseInt(match[1], 10);
                            if (parsed > bestWidth) bestWidth = parsed;
                        }
                    }
                    const keep = metas[0];
                    for (let i = 1; i < metas.length; i++) {
                        metas[i].remove();
                    }
                    const target = 'width=' + bestWidth;
                    if (keep.getAttribute('content') !== target) {
                        keep.setAttribute('content', target);
                    }
                } else if (document.head) {
                    const meta = document.createElement('meta');
                    meta.setAttribute('name', 'viewport');
                    meta.setAttribute('content', 'width=' + MIN_WIDTH);
                    document.head.appendChild(meta);
                }
            };
            let headObserved = false;
            const observeOpts = { childList: true, subtree: true, attributes: true, attributeFilter: ['content', 'name'] };
            const observer = new MutationObserver(() => {
                if (!headObserved && document.head) {
                    headObserved = true;
                    observer.disconnect();
                    observer.observe(document.head, observeOpts);
                }
                enforce();
            });
            try {
                if (document.head) {
                    headObserved = true;
                    observer.observe(document.head, observeOpts);
                } else {
                    observer.observe(document, observeOpts);
                }
            } catch (e) {}
            enforce();
            if (document.readyState === 'loading') {
                document.addEventListener('DOMContentLoaded', enforce, { once: true });
            }
        })();
    """.trimIndent()
}
