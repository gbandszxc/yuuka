package com.github.gbandszxc.yuuka.plugin

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.util.Locale

object PluginIds {
    const val ADBLOCK = "adblock"
    const val READER = "reader"
    const val DEVTOOLS = "devtools"
    const val MEDIA_SNIFFER = "media_sniffer"
    const val WEB_DARK = "web_dark"
    const val UNLOCK_COPY_ZOOM = "unlock_copy_zoom"
    const val APPLINK_GUARD = "applink_guard"
}

class AdBlockPlugin(
    private val baseHostsProvider: () -> Set<String>,
) : YuukaPlugin {
    constructor(baseHosts: Set<String>) : this({ baseHosts })

    override val id: String = PluginIds.ADBLOCK
    override val iconKey: String = "shield"
    override val hasSettings: Boolean = true
    override val defaultEnabled: Boolean = false

    @Volatile
    private var loadedBaseHosts: Set<String>? = null

    private data class ParsedConfig(
        val rawJson: String,
        val customBlockHosts: Set<String>,
        val allowHosts: Set<String>,
    )

    @Volatile
    private var cachedConfig = ParsedConfig("{}", emptySet(), emptySet())

    fun trimMemory() {
        synchronized(this) {
            loadedBaseHosts = null
            cachedConfig = ParsedConfig("{}", emptySet(), emptySet())
        }
    }

    fun updateConfig(configJson: String) {
        parseConfig(configJson)
    }

    private fun baseHosts(): Set<String> {
        loadedBaseHosts?.let { return it }
        return synchronized(this) {
            loadedBaseHosts ?: baseHostsProvider().also { loadedBaseHosts = it }
        }
    }

    override fun onInterceptRequest(
        tabId: String,
        request: WebResourceRequest,
        configJson: String,
    ): WebResourceResponse? {
        val host = request.url?.host?.lowercase(Locale.US)?.trimEnd('.') ?: return null
        if (host.isEmpty()) return null
        if (matchesDomainSet(host, PROTECTED_MEDIA_HOSTS)) return null
        val config = parseConfig(configJson)
        if (config.allowHosts.isNotEmpty() && matchesDomainSet(host, config.allowHosts)) return null
        val blocked = matchesDomainSet(host, baseHosts()) ||
            (config.customBlockHosts.isNotEmpty() && matchesDomainSet(host, config.customBlockHosts))
        if (!blocked) return null
        return WebResourceResponse(
            "text/plain",
            "utf-8",
            200,
            "OK",
            mapOf("Access-Control-Allow-Origin" to "*"),
            ByteArrayInputStream(ByteArray(0)),
        )
    }

    private fun parseConfig(configJson: String): ParsedConfig {
        val current = cachedConfig
        if (current.rawJson === configJson || current.rawJson == configJson) return current
        return synchronized(this) {
            val recheck = cachedConfig
            if (recheck.rawJson === configJson || recheck.rawJson == configJson) return@synchronized recheck
            runCatching {
                val obj = JSONObject(configJson.ifBlank { "{}" })
                ParsedConfig(
                    rawJson = configJson,
                    customBlockHosts = extractDomainSet(obj, "customDomains", "blockedDomains", "subscribedDomains"),
                    allowHosts = extractDomainSet(obj, "allowDomains", "whitelist"),
                )
            }.getOrElse {
                ParsedConfig(configJson, emptySet(), emptySet())
            }.also { cachedConfig = it }
        }
    }

    companion object {
        private val PROTECTED_MEDIA_HOSTS = setOf(
            "sinaimg.cn",
            "twimg.com",
            "bilivideo.com",
            "hdslb.com",
            "pximg.net",
            "weibo.com",
            "x.com",
            "twitter.com",
            "github.com",
            "githubusercontent.com",
            "greasyfork.org",
            "googlevideo.com",
        )

        private fun matchesDomainSet(host: String, domainSet: Set<String>): Boolean {
            if (domainSet.isEmpty()) return false
            var candidate = host
            while (true) {
                if (candidate in domainSet) return true
                val dotIndex = candidate.indexOf('.')
                if (dotIndex < 0 || dotIndex + 1 >= candidate.length) return false
                candidate = candidate.substring(dotIndex + 1)
            }
        }

        private fun extractDomainSet(obj: JSONObject, vararg keys: String): Set<String> {
            val result = HashSet<String>()
            for (key in keys) {
                val value = obj.opt(key) ?: continue
                when (value) {
                    is JSONArray -> {
                        for (i in 0 until value.length()) {
                            normalizeHost(value.optString(i))?.let { result += it }
                        }
                    }
                    is String -> {
                        value.split(',', '\n', ';', ' ').forEach { token ->
                            normalizeHost(token)?.let { result += it }
                        }
                    }
                }
            }
            return result
        }

        private fun normalizeHost(raw: String): String? {
            val cleaned = raw.trim()
                .removePrefix("https://")
                .removePrefix("http://")
                .substringBefore('/')
                .substringBefore(':')
                .trimEnd('.')
                .lowercase(Locale.US)
            return cleaned.takeIf { it.isNotEmpty() && '.' in it }
        }
    }
}

class ReaderPlugin : YuukaPlugin {
    override val id: String = PluginIds.READER
    override val iconKey: String = "article"
    override val hasSettings: Boolean = false
    override val defaultEnabled: Boolean = false

    companion object {
        val EXTRACT_EXPRESSION_JS: String = """
            (function() {
                try {
                    var ogTitle = document.querySelector('meta[property="og:title"]');
                    var h1 = document.querySelector('article h1, main h1, h1');
                    var title = (ogTitle && ogTitle.content) || (h1 && h1.innerText) || document.title || '';
                    title = title.trim();
                    var authorEl = document.querySelector('meta[name="author"], [rel="author"], .author, .byline');
                    var byline = '';
                    if (authorEl) {
                        byline = (authorEl.content || authorEl.innerText || '').trim();
                    }
                    var root = document.querySelector('article, [role="main"], main');
                    if (!root) {
                        var candidates = Array.prototype.slice.call(document.querySelectorAll('div, section'));
                        var bestScore = -1;
                        for (var i = 0; i < candidates.length; i++) {
                            var el = candidates[i];
                            var ps = el.querySelectorAll('p');
                            if (ps.length < 2) continue;
                            var textLen = (el.innerText || '').trim().length;
                            if (textLen < 200) continue;
                            var linkLen = 0;
                            var links = el.querySelectorAll('a');
                            for (var j = 0; j < links.length; j++) {
                                linkLen += (links[j].innerText || '').length;
                            }
                            var score = textLen - linkLen * 1.5 + ps.length * 40;
                            if (score > bestScore) {
                                bestScore = score;
                                root = el;
                            }
                        }
                    }
                    var source = root || document.body;
                    if (!source) return null;
                    var clone = source.cloneNode(true);
                    var junk = clone.querySelectorAll('script, style, noscript, iframe, svg, form, button, input, select, textarea, nav, header, footer, aside, [role="navigation"], [role="banner"], [role="complementary"], .sidebar, .ad, .ads, .advertisement, .comment, .comments');
                    for (var k = 0; k < junk.length; k++) {
                        junk[k].remove();
                    }
                    var nodes = Array.prototype.slice.call(clone.querySelectorAll('*'));
                    for (var n = 0; n < nodes.length; n++) {
                        var node = nodes[n];
                        if (node.tagName === 'IMG') {
                            var src = node.getAttribute('src') || node.getAttribute('data-src') || '';
                            if (src) node.setAttribute('src', src);
                        }
                        var attrs = Array.prototype.slice.call(node.attributes);
                        for (var a = 0; a < attrs.length; a++) {
                            var attrName = attrs[a].name.toLowerCase();
                            if (!(node.tagName === 'A' && attrName === 'href') && !(node.tagName === 'IMG' && (attrName === 'src' || attrName === 'alt'))) {
                                node.removeAttribute(attrs[a].name);
                            }
                        }
                    }
                    var text = (clone.innerText || clone.textContent || '').replace(/\n{3,}/g, '\n\n').trim();
                    return JSON.stringify({
                        title: title,
                        byline: byline,
                        html: clone.innerHTML,
                        text: text
                    });
                } catch (e) {
                    return null;
                }
            })()
        """.trimIndent()

        fun parseArticleJson(rawResult: String?): ReaderArticle? {
            if (rawResult.isNullOrBlank() || rawResult == "null") return null
            return runCatching {
                val token = JSONTokener(rawResult).nextValue()
                val obj = when (token) {
                    is JSONObject -> token
                    is String -> {
                        if (token.isBlank() || token == "null") return null
                        JSONObject(token)
                    }
                    else -> return null
                }
                val text = obj.optString("text", "")
                val html = obj.optString("html", "")
                if (text.isBlank() && html.isBlank()) return null
                ReaderArticle(
                    title = obj.optString("title", ""),
                    byline = obj.optString("byline", ""),
                    html = html,
                    text = text,
                )
            }.getOrNull()
        }
    }
}

class DevToolsPlugin : YuukaPlugin {
    override val id: String = PluginIds.DEVTOOLS
    override val iconKey: String = "terminal"
    override val hasSettings: Boolean = false
    override val defaultEnabled: Boolean = false

    override fun documentStartJs(configJson: String): String = """
        (function() {
            if (window.__yuukaDevToolsInstalled) return;
            window.__yuukaDevToolsInstalled = true;
            var formatArg = function(arg) {
                if (arg === undefined) return 'undefined';
                if (arg === null) return 'null';
                if (typeof arg === 'string') return arg;
                if (arg instanceof Error) return arg.stack || (arg.name + ': ' + arg.message);
                try { return JSON.stringify(arg); } catch (e) { return String(arg); }
            };
            var emit = function(level, args, source) {
                try {
                    var msg = Array.prototype.map.call(args, formatArg).join(' ');
                    if (window.__YuukaPluginBridge && window.__YuukaPluginBridge.onConsoleLog) {
                        window.__YuukaPluginBridge.onConsoleLog(level, msg, source || location.href);
                    }
                } catch (_) {}
            };
            ['log', 'info', 'warn', 'error'].forEach(function(level) {
                var orig = console[level];
                console[level] = function() {
                    emit(level, arguments, location.href);
                    if (orig) return orig.apply(console, arguments);
                };
            });
            window.addEventListener('error', function(ev) {
                var detail = (ev.message || 'Script error') + (ev.filename ? (' (' + ev.filename + ':' + ev.lineno + ')') : '');
                emit('error', [detail], ev.filename || location.href);
            });
            window.addEventListener('unhandledrejection', function(ev) {
                emit('error', ['UnhandledPromiseRejection:', ev.reason], location.href);
            });
            window.__yuukaDevTools = {
                summary: function() {
                    return JSON.stringify({
                        url: location.href,
                        title: document.title,
                        cookies: document.cookie,
                        localStorageKeys: Object.keys(localStorage || {}),
                        sessionStorageKeys: Object.keys(sessionStorage || {}),
                        domNodes: document.getElementsByTagName('*').length,
                        userAgent: navigator.userAgent
                    });
                }
            };
        })();
    """.trimIndent()
}

class MediaSnifferPlugin(
    private val onCandidateDetected: (SniffedMediaCandidate) -> Unit,
) : YuukaPlugin {
    override val id: String = PluginIds.MEDIA_SNIFFER
    override val iconKey: String = "movie"
    override val hasSettings: Boolean = false
    override val defaultEnabled: Boolean = false

    override fun onInterceptRequest(
        tabId: String,
        request: WebResourceRequest,
        configJson: String,
    ): WebResourceResponse? {
        val url = request.url?.toString() ?: return null
        val mimeType = inferMediaMimeType(url) ?: return null
        val title = request.url?.lastPathSegment?.takeIf { it.isNotBlank() } ?: url
        onCandidateDetected(
            SniffedMediaCandidate(
                tabId = tabId,
                url = url,
                mimeType = mimeType,
                title = title,
            ),
        )
        return null
    }

    override fun documentEndJs(configJson: String): String = """
        (function() {
            var scan = function() {
                if (!window.__YuukaPluginBridge || !window.__YuukaPluginBridge.onMediaSniffed) return;
                var els = document.querySelectorAll('video, audio, source');
                for (var i = 0; i < els.length; i++) {
                    var el = els[i];
                    var src = el.currentSrc || el.src || el.getAttribute('src') || '';
                    if (!src || src.indexOf('http') !== 0) continue;
                    var type = el.getAttribute('type') || (el.tagName === 'AUDIO' ? 'audio/*' : 'video/*');
                    window.__YuukaPluginBridge.onMediaSniffed(src, type, document.title || src);
                }
            };
            scan();
            setTimeout(scan, 1500);
        })();
    """.trimIndent()

    companion object {
        private val MEDIA_EXTENSIONS = mapOf(
            "m3u8" to "application/vnd.apple.mpegurl",
            "mpd" to "application/dash+xml",
            "mp4" to "video/mp4",
            "webm" to "video/webm",
            "mov" to "video/quicktime",
            "mp3" to "audio/mpeg",
            "m4a" to "audio/mp4",
            "aac" to "audio/aac",
            "flac" to "audio/flac",
        )

        fun inferMediaMimeType(url: String): String? {
            val clean = url.substringBefore('?').substringBefore('#').lowercase(Locale.US)
            val dot = clean.lastIndexOf('.')
            if (dot < 0 || dot + 1 >= clean.length) return null
            val ext = clean.substring(dot + 1)
            return MEDIA_EXTENSIONS[ext]
        }
    }
}

class WebDarkPlugin : YuukaPlugin {
    override val id: String = PluginIds.WEB_DARK
    override val iconKey: String = "dark_mode"
    override val hasSettings: Boolean = false
    override val defaultEnabled: Boolean = false

    override fun documentStartJs(configJson: String): String = DARK_SCRIPT

    companion object {
        private val DARK_SCRIPT = """
            (function() {
                var applyDark = function() {
                    var root = document.documentElement;
                    if (!root) return;
                    if (document.getElementById('__yuuka_web_dark')) return;
                    if (document.body) {
                        var bg = getComputedStyle(document.body).backgroundColor;
                        var m = bg && bg.match(/\d+/g);
                        if (m && m.length >= 3) {
                            var alpha = m.length >= 4 ? parseFloat(m[3]) : 1;
                            var lum = 0.299 * parseInt(m[0], 10) + 0.587 * parseInt(m[1], 10) + 0.114 * parseInt(m[2], 10);
                            if (alpha > 0.2 && lum < 85) return;
                        }
                    }
                    var style = document.createElement('style');
                    style.id = '__yuuka_web_dark';
                    style.textContent = [
                        'html, body { background-color: #14161a !important; color: #e3e6ec !important; }',
                        'body *:not(img):not(video):not(canvas):not(svg):not(path):not(picture) {',
                        '  border-color: #2e333d !important;',
                        '}',
                        'div, section, article, main, aside, header, footer, nav, ul, li, table, td, th, tr, pre, code, blockquote, form, input, textarea, select {',
                        '  background-color: #191c22 !important;',
                        '  color: #e3e6ec !important;',
                        '}',
                        'a, a * { color: #8ab4f8 !important; }',
                        'img, video, canvas, svg { filter: brightness(0.92) !important; }'
                    ].join('\n');
                    (document.head || root).appendChild(style);
                };
                applyDark();
                if (document.readyState === 'loading') {
                    document.addEventListener('DOMContentLoaded', applyDark, { once: true });
                }
            })();
        """.trimIndent()
    }
}

class UnlockCopyZoomPlugin : YuukaPlugin {
    override val id: String = PluginIds.UNLOCK_COPY_ZOOM
    override val iconKey: String = "content_copy"
    override val hasSettings: Boolean = false
    override val defaultEnabled: Boolean = false

    override fun documentStartJs(configJson: String): String = UNLOCK_SCRIPT

    companion object {
        // Excludes button/[role=button] so userscript floating button long-press interactions stay intact.
        private val UNLOCK_SCRIPT = """
            (function() {
                var unlock = function() {
                    var root = document.documentElement;
                    if (!root) return;
                    if (!document.getElementById('__yuuka_unlock_style')) {
                        var style = document.createElement('style');
                        style.id = '__yuuka_unlock_style';
                        style.textContent = '*:not(button):not([role="button"]) { -webkit-user-select: text !important; user-select: text !important; -webkit-touch-callout: default !important; }';
                        (document.head || root).appendChild(style);
                    }
                    var vp = document.querySelector('meta[name="viewport"]');
                    if (vp && vp.content) {
                        var updated = vp.content
                            .replace(/user-scalable\s*=\s*(no|0)/gi, 'user-scalable=yes')
                            .replace(/maximum-scale\s*=\s*[0-9.]+/gi, 'maximum-scale=5.0');
                        if (updated !== vp.content) vp.content = updated;
                    }
                    document.oncopy = null;
                    document.oncut = null;
                    document.onselectstart = null;
                    if (document.body) {
                        document.body.oncopy = null;
                        document.body.oncut = null;
                        document.body.onselectstart = null;
                    }
                };
                if (!window.__yuukaUnlockListeners) {
                    window.__yuukaUnlockListeners = true;
                    ['copy', 'cut', 'selectstart'].forEach(function(evt) {
                        window.addEventListener(evt, function(e) { e.stopPropagation(); }, true);
                    });
                }
                unlock();
                if (document.readyState === 'loading') {
                    document.addEventListener('DOMContentLoaded', unlock, { once: true });
                }
            })();
        """.trimIndent()
    }
}

class AppLinkGuardPlugin : YuukaPlugin {
    override val id: String = PluginIds.APPLINK_GUARD
    override val iconKey: String = "link_off"
    override val hasSettings: Boolean = true
    override val defaultEnabled: Boolean = false

    override fun onExternalScheme(url: String, configJson: String): ExternalSchemeDecision {
        val scheme = url.substringBefore(':', "").lowercase(Locale.US).trim()
        if (scheme.isEmpty() || scheme in SAFE_WEB_SCHEMES) return ExternalSchemeDecision.Pass
        val allowedSchemes = parseAllowedSchemes(configJson)
        if (scheme in allowedSchemes) return ExternalSchemeDecision.Pass
        if (scheme in BLOCKED_EXACT_SCHEMES || scheme.startsWith("snssdk")) {
            return ExternalSchemeDecision.Block
        }
        return ExternalSchemeDecision.Pass
    }

    private fun parseAllowedSchemes(configJson: String): Set<String> = runCatching {
        val obj = JSONObject(configJson.ifBlank { "{}" })
        val arr = obj.optJSONArray("allowedSchemes") ?: return emptySet()
        buildSet {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim().lowercase(Locale.US).removeSuffix("://")
                if (s.isNotEmpty()) add(s)
            }
        }
    }.getOrDefault(emptySet())

    companion object {
        private val SAFE_WEB_SCHEMES = setOf("http", "https", "about", "data", "blob", "javascript", "file")

        private val BLOCKED_EXACT_SCHEMES = setOf(
            "intent",
            "tbopen",
            "taobao",
            "tmall",
            "zhihu",
            "bilibili",
            "baiduboxapp",
            "weixin",
            "alipays",
            "alipay",
            "jd",
            "openapp.jdmobile",
            "pinduoduo",
            "xhsdiscover",
            "sinaweibo",
            "weibointernational",
            "douyin",
            "aweme",
            "kuaishou",
            "kwai",
            "meituan",
            "imeituan",
            "dianping",
            "eleme",
            "qqnews",
            "mqqapi",
            "tim",
            "ucbrowser",
            "quark",
            "market",
        )
    }
}
