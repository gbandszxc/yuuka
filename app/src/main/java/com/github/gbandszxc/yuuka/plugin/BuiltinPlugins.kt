package com.github.gbandszxc.yuuka.plugin

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import com.github.gbandszxc.yuuka.ai.DevToolsRuntimeJs
import com.github.gbandszxc.yuuka.browser.SniffedMediaKind
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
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
    const val AI_TRANSLATE = "ai_translate"
    const val AI_SUMMARY = "ai_summary"
    const val AI_AUTOFILL = "ai_autofill"
    const val AI_USERSCRIPT = "ai_userscript"

    val AI_FEATURE_IDS: Set<String> = setOf(
        DEVTOOLS,
        AI_TRANSLATE,
        AI_SUMMARY,
        AI_AUTOFILL,
        AI_USERSCRIPT,
    )

    val AI_CACHE_PLUGIN_IDS: Set<String> = setOf(
        AI_TRANSLATE,
        AI_SUMMARY,
        AI_AUTOFILL,
        AI_USERSCRIPT,
    )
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

    override fun documentStartJs(configJson: String): String = RUNTIME_JS

    companion object {
        private val JS_EXTENSIONS = setOf("js", "mjs", "cjs")
        private val CSS_EXTENSIONS = setOf("css")
        private val IMG_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "avif", "bmp", "svg", "ico")
        private val MEDIA_EXTENSIONS = setOf("m3u8", "mpd", "mp4", "webm", "mov", "mkv", "m4v", "mp3", "m4a", "aac", "flac", "ogg", "opus", "wav", "weba")
        private val FONT_EXTENSIONS = setOf("woff", "woff2", "ttf", "otf", "eot")

        fun inferResourceType(url: String, acceptHeader: String?, isMainFrame: Boolean): String {
            if (isMainFrame) return "doc"
            val clean = url.substringBefore('?').substringBefore('#').lowercase(Locale.US)
            val dot = clean.lastIndexOf('.')
            if (dot >= 0 && dot + 1 < clean.length) {
                val ext = clean.substring(dot + 1)
                when {
                    ext in JS_EXTENSIONS -> return "js"
                    ext in CSS_EXTENSIONS -> return "css"
                    ext in IMG_EXTENSIONS -> return "img"
                    ext in MEDIA_EXTENSIONS -> return "media"
                    ext in FONT_EXTENSIONS -> return "font"
                }
            }
            val accept = acceptHeader?.lowercase(Locale.US).orEmpty()
            return when {
                "text/html" in accept -> "doc"
                "text/css" in accept -> "css"
                "image/" in accept -> "img"
                "video/" in accept || "audio/" in accept -> "media"
                "javascript" in accept -> "js"
                "font/" in accept -> "font"
                else -> "other"
            }
        }

        val RUNTIME_JS: String = """
            ${DevToolsRuntimeJs.NETWORK_BUFFER_INIT_JS}
            (function() {
                if (window.__yuukaDevToolsInstalled) return;
                window.__yuukaDevToolsInstalled = true;
                var formatNode = function(el) {
                    var tag = (el.tagName || '').toLowerCase();
                    if (!tag) return el.nodeName || String(el);
                    var id = el.id ? '#' + el.id : '';
                    var cls = '';
                    if (typeof el.className === 'string' && el.className.trim()) {
                        cls = '.' + el.className.trim().split(/\s+/).slice(0, 3).join('.');
                    }
                    return '<' + tag + id + cls + '>';
                };
                var formatArg = function(arg) {
                    if (arg === undefined) return 'undefined';
                    if (arg === null) return 'null';
                    if (typeof arg === 'string') return arg;
                    if (arg instanceof Error) return arg.stack || (arg.name + ': ' + arg.message);
                    if (typeof Element !== 'undefined' && arg instanceof Element) return formatNode(arg);
                    if (typeof NodeList !== 'undefined' && arg instanceof NodeList) {
                        return 'NodeList(' + arg.length + ') [' + Array.prototype.slice.call(arg, 0, 8).map(formatArg).join(', ') + ']';
                    }
                    try {
                        var seen = new WeakSet();
                        return JSON.stringify(arg, function(k, v) {
                            if (typeof Element !== 'undefined' && v instanceof Element) return formatNode(v);
                            if (typeof v === 'object' && v !== null) {
                                if (seen.has(v)) return '[Circular]';
                                seen.add(v);
                            }
                            return v;
                        });
                    } catch (e) {
                        return String(arg);
                    }
                };
                var emit = function(level, args, source) {
                    try {
                        var msg = Array.prototype.map.call(args, formatArg).join(' ');
                        if (window.__YuukaPluginBridge && window.__YuukaPluginBridge.onConsoleLog) {
                            window.__YuukaPluginBridge.onConsoleLog(level, msg, source || location.href);
                        }
                    } catch (_) {}
                };
                var emitNetwork = function(payload) {
                    try {
                        if (window.__YuukaPluginBridge && window.__YuukaPluginBridge.onNetworkEvent) {
                            window.__YuukaPluginBridge.onNetworkEvent(JSON.stringify(payload));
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

                var truncateText = function(val, limit) {
                    if (val === undefined || val === null) return '';
                    var s = typeof val === 'string' ? val : (function() {
                        try { return String(val); } catch (_) { return ''; }
                    })();
                    return s.length > limit ? s.slice(0, limit) + '…' : s;
                };
                var isTextualType = function(ct) {
                    if (!ct) return true;
                    var lower = ct.toLowerCase();
                    return lower.indexOf('json') >= 0 || lower.indexOf('text') >= 0 ||
                        lower.indexOf('xml') >= 0 || lower.indexOf('javascript') >= 0 ||
                        lower.indexOf('x-www-form-urlencoded') >= 0;
                };
                var recordNetBodies = function(reqBody, respBody) {
                    try {
                        if (window.__yuukaDevToolsNet && window.__yuukaDevToolsNet.record) {
                            return window.__yuukaDevToolsNet.record(reqBody, respBody) || '';
                        }
                    } catch (_) {}
                    return '';
                };
                var origFetch = window.fetch;
                if (typeof origFetch === 'function') {
                    window.fetch = function(input, init) {
                        var start = Date.now();
                        var url = '';
                        var method = 'GET';
                        var rawReqBody = '';
                        var reqBody = '';
                        try {
                            if (typeof input === 'string') url = input;
                            else if (input && typeof input.url === 'string') {
                                url = input.url;
                                method = input.method || method;
                            } else url = String(input);
                            if (init && init.method) method = String(init.method);
                            if (init && init.body && typeof init.body === 'string') {
                                rawReqBody = init.body;
                                reqBody = truncateText(rawReqBody, 2048);
                            }
                        } catch (_) {}
                        try {
                            url = new URL(url, location.href).href;
                        } catch (_) {}
                        method = method.toUpperCase();
                        return origFetch.apply(this, arguments).then(function(resp) {
                            var dur = Date.now() - start;
                            var ct = '';
                            try { ct = resp.headers.get('content-type') || ''; } catch (_) {}
                            if (isTextualType(ct) && resp.clone) {
                                resp.clone().text().then(function(txt) {
                                    var netId = recordNetBodies(rawReqBody, txt);
                                    emitNetwork({
                                        netId: netId,
                                        method: method,
                                        url: url,
                                        type: 'fetch',
                                        status: resp.status,
                                        durationMs: dur,
                                        contentType: ct,
                                        requestBody: reqBody,
                                        responsePreview: truncateText(txt, 4096)
                                    });
                                }).catch(function() {
                                    var netId = recordNetBodies(rawReqBody, '');
                                    emitNetwork({
                                        netId: netId,
                                        method: method, url: url, type: 'fetch', status: resp.status,
                                        durationMs: dur, contentType: ct, requestBody: reqBody, responsePreview: ''
                                    });
                                });
                            } else {
                                var netId = recordNetBodies(rawReqBody, '');
                                emitNetwork({
                                    netId: netId,
                                    method: method, url: url, type: 'fetch', status: resp.status,
                                    durationMs: dur, contentType: ct, requestBody: reqBody, responsePreview: ''
                                });
                            }
                            return resp;
                        }).catch(function(err) {
                            var errText = err && err.message ? err.message : String(err);
                            var netId = recordNetBodies(rawReqBody, errText);
                            emitNetwork({
                                netId: netId,
                                method: method, url: url, type: 'fetch', status: 0,
                                durationMs: Date.now() - start, contentType: '', requestBody: reqBody,
                                responsePreview: truncateText(errText, 1024)
                            });
                            throw err;
                        });
                    };
                }

                var origOpen = XMLHttpRequest.prototype.open;
                var origSend = XMLHttpRequest.prototype.send;
                XMLHttpRequest.prototype.open = function(method, url) {
                    var resolved = url ? String(url) : '';
                    try { resolved = new URL(resolved, location.href).href; } catch (_) {}
                    this.__yuukaNetMeta = { method: String(method || 'GET').toUpperCase(), url: resolved, start: 0 };
                    return origOpen.apply(this, arguments);
                };
                XMLHttpRequest.prototype.send = function(body) {
                    var xhr = this;
                    var meta = xhr.__yuukaNetMeta;
                    if (meta) {
                        meta.start = Date.now();
                        meta.rawReqBody = typeof body === 'string' ? body : '';
                        meta.reqBody = meta.rawReqBody ? truncateText(meta.rawReqBody, 2048) : '';
                        xhr.addEventListener('loadend', function() {
                            var ct = '';
                            try { ct = xhr.getResponseHeader('content-type') || ''; } catch (_) {}
                            var rawResp = '';
                            var preview = '';
                            if (isTextualType(ct) && (!xhr.responseType || xhr.responseType === 'text')) {
                                try {
                                    rawResp = xhr.responseText || '';
                                    preview = truncateText(rawResp, 4096);
                                } catch (_) {}
                            }
                            var netId = recordNetBodies(meta.rawReqBody, rawResp);
                            emitNetwork({
                                netId: netId,
                                method: meta.method,
                                url: meta.url,
                                type: 'xhr',
                                status: xhr.status || 0,
                                durationMs: Date.now() - meta.start,
                                contentType: ct,
                                requestBody: meta.reqBody,
                                responsePreview: preview
                            });
                        }, { once: true });
                    }
                    return origSend.apply(this, arguments);
                };

                var escapeIdent = function(s) {
                    if (window.CSS && CSS.escape) return CSS.escape(s);
                    return String(s).replace(/([^\w-])/g, '\\' + '\x241');
                };
                var buildSelector = function(el) {
                    if (!el || el.nodeType !== 1) return '';
                    if (el.id) return '#' + escapeIdent(el.id);
                    var parts = [];
                    var cur = el;
                    while (cur && cur.nodeType === 1 && parts.length < 6) {
                        var tag = cur.tagName.toLowerCase();
                        if (cur.id) {
                            parts.unshift('#' + escapeIdent(cur.id));
                            break;
                        }
                        var part = tag;
                        var parent = cur.parentElement;
                        if (parent) {
                            var siblings = Array.prototype.filter.call(parent.children, function(c) { return c.tagName === cur.tagName; });
                            if (siblings.length > 1) {
                                part += ':nth-of-type(' + (siblings.indexOf(cur) + 1) + ')';
                            }
                        }
                        parts.unshift(part);
                        if (tag === 'body' || tag === 'html') break;
                        cur = parent;
                    }
                    return parts.join(' > ');
                };
                var serializeElement = function(el) {
                    if (!el || el.nodeType !== 1) return null;
                    window.$0 = el;
                    var rect = el.getBoundingClientRect();
                    var cs = getComputedStyle(el);
                    var attrs = [];
                    for (var i = 0; i < Math.min(el.attributes.length, 40); i++) {
                        var a = el.attributes[i];
                        attrs.push({ k: a.name, v: truncateText(a.value, 500) });
                    }
                    var path = [];
                    var anc = el;
                    while (anc && anc.nodeType === 1 && path.length < 8) {
                        path.unshift({ label: formatNode(anc), selector: buildSelector(anc) });
                        if (anc.tagName.toLowerCase() === 'html') break;
                        anc = anc.parentElement;
                    }
                    var children = [];
                    for (var c = 0; c < Math.min(el.children.length, 24); c++) {
                        var ch = el.children[c];
                        children.push({ label: formatNode(ch), selector: buildSelector(ch) });
                    }
                    return JSON.stringify({
                        tag: el.tagName.toLowerCase(),
                        id: el.id || '',
                        className: typeof el.className === 'string' ? el.className : '',
                        selector: buildSelector(el),
                        path: path,
                        rect: { w: Math.round(rect.width), h: Math.round(rect.height) },
                        styles: {
                            display: cs.display,
                            position: cs.position,
                            color: cs.color,
                            backgroundColor: cs.backgroundColor,
                            fontSize: cs.fontSize,
                            margin: cs.margin,
                            padding: cs.padding,
                            zIndex: cs.zIndex
                        },
                        attrs: attrs,
                        children: children,
                        text: truncateText(el.innerText || el.textContent || '', 1200),
                        outerHTML: truncateText(el.outerHTML || '', 6000)
                    });
                };

                var flashTimer = null;
                var ensureBox = function(id) {
                    var box = document.getElementById(id);
                    if (!box) {
                        box = document.createElement('div');
                        box.id = id;
                        box.style.cssText = 'position:fixed;pointer-events:none;z-index:2147483646;border:2px solid #2563EB;background:rgba(37,99,235,0.18);border-radius:4px;box-sizing:border-box;display:none;';
                        var badge = document.createElement('div');
                        badge.style.cssText = 'position:fixed;pointer-events:none;z-index:2147483647;background:#2563EB;color:#fff;font:11px/1.3 monospace;padding:2px 6px;border-radius:4px;white-space:nowrap;max-width:85vw;overflow:hidden;text-overflow:ellipsis;';
                        box.__badge = badge;
                        (document.documentElement || document.body).appendChild(box);
                        (document.documentElement || document.body).appendChild(badge);
                    }
                    return box;
                };
                var positionBox = function(box, el) {
                    if (!el || el.nodeType !== 1 || el.id === '__yuuka_picker_box' || el.id === '__yuuka_flash_box') return;
                    var r = el.getBoundingClientRect();
                    box.style.display = 'block';
                    box.style.left = r.left + 'px';
                    box.style.top = r.top + 'px';
                    box.style.width = Math.max(2, r.width) + 'px';
                    box.style.height = Math.max(2, r.height) + 'px';
                    var badge = box.__badge;
                    badge.style.display = 'block';
                    badge.textContent = formatNode(el) + '  ' + Math.round(r.width) + '×' + Math.round(r.height);
                    var top = r.top > 24 ? r.top - 22 : Math.min(window.innerHeight - 24, r.bottom + 4);
                    badge.style.left = Math.max(4, Math.min(window.innerWidth - 160, r.left)) + 'px';
                    badge.style.top = Math.max(4, top) + 'px';
                };
                var hideBox = function(box) {
                    if (!box) return;
                    box.style.display = 'none';
                    if (box.__badge) box.__badge.style.display = 'none';
                };

                var pickerState = null;
                var stopPicker = function() {
                    if (!pickerState) return;
                    window.removeEventListener('touchstart', pickerState.onMove, true);
                    window.removeEventListener('touchmove', pickerState.onMove, true);
                    window.removeEventListener('touchend', pickerState.onEnd, true);
                    window.removeEventListener('click', pickerState.onClick, true);
                    hideBox(document.getElementById('__yuuka_picker_box'));
                    pickerState = null;
                };
                var pickTargetAt = function(x, y) {
                    var box = document.getElementById('__yuuka_picker_box');
                    if (box) { box.style.display = 'none'; if (box.__badge) box.__badge.style.display = 'none'; }
                    var el = document.elementFromPoint(x, y);
                    if (!el || el.nodeType !== 1) return null;
                    return el;
                };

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
                    },
                    evalCommand: function(code) {
                        var runFn = function(src) {
                            return new Function('$0', '$', '$$', src)(
                                window.$0 || null,
                                function(s) { return document.querySelector(s); },
                                function(s) { return Array.prototype.slice.call(document.querySelectorAll(s)); }
                            );
                        };
                        try {
                            var value;
                            try {
                                value = runFn('return (' + code + ');');
                            } catch (err) {
                                if (err instanceof SyntaxError) {
                                    value = runFn(code);
                                } else {
                                    throw err;
                                }
                            }
                            if (value && typeof value.then === 'function') {
                                value.then(
                                    function(res) { emit('result', ['Promise fulfilled:', res], location.href); },
                                    function(rej) { emit('error', ['Promise rejected:', rej], location.href); }
                                );
                                return JSON.stringify({ ok: true, value: 'Promise { <pending> }' });
                            }
                            return JSON.stringify({ ok: true, value: formatArg(value) });
                        } catch (e) {
                            return JSON.stringify({ ok: false, value: formatArg(e) });
                        }
                    },
                    getSource: function(maxChars) {
                        var limit = maxChars || 180000;
                        var dt = '';
                        if (document.doctype) {
                            dt = '<!DOCTYPE ' + document.doctype.name + '>\n';
                        }
                        var full = dt + (document.documentElement ? document.documentElement.outerHTML : '');
                        return JSON.stringify({
                            html: full.length > limit ? full.slice(0, limit) : full,
                            truncated: full.length > limit,
                            totalLength: full.length
                        });
                    },
                    querySelector: function(sel) {
                        try {
                            var el = sel ? document.querySelector(sel) : (window.$0 || document.body);
                            return serializeElement(el);
                        } catch (e) {
                            return null;
                        }
                    },
                    queryMatches: function(sel) {
                        try {
                            var list = document.querySelectorAll(sel);
                            var out = [];
                            for (var i = 0; i < Math.min(list.length, 30); i++) {
                                out.push({ label: formatNode(list[i]), selector: buildSelector(list[i]) });
                            }
                            return JSON.stringify({ count: list.length, items: out });
                        } catch (e) {
                            return JSON.stringify({ count: 0, items: [] });
                        }
                    },
                    highlightSelector: function(sel) {
                        try {
                            var el = sel ? document.querySelector(sel) : window.$0;
                            if (!el) return false;
                            el.scrollIntoView({ behavior: 'smooth', block: 'center' });
                            var box = ensureBox('__yuuka_flash_box');
                            positionBox(box, el);
                            if (flashTimer) clearTimeout(flashTimer);
                            flashTimer = setTimeout(function() { hideBox(box); }, 1500);
                            return true;
                        } catch (_) {
                            return false;
                        }
                    },
                    editSelected: function(mode, value) {
                        var el = window.$0;
                        if (!el || el.nodeType !== 1) return null;
                        try {
                            if (mode === 'innerText') {
                                el.innerText = value;
                            } else if (mode === 'style') {
                                el.setAttribute('style', value);
                            } else if (mode === 'outerHTML') {
                                var wrapper = document.createElement('div');
                                wrapper.innerHTML = value;
                                var replacement = wrapper.firstElementChild;
                                if (replacement && el.parentNode) {
                                    el.parentNode.replaceChild(replacement, el);
                                    el = replacement;
                                }
                            } else if (mode === 'toggleHide') {
                                if (el.dataset.yuukaPrevDisplay !== undefined) {
                                    el.style.display = el.dataset.yuukaPrevDisplay;
                                    delete el.dataset.yuukaPrevDisplay;
                                } else {
                                    el.dataset.yuukaPrevDisplay = el.style.display || '';
                                    el.style.setProperty('display', 'none', 'important');
                                }
                            } else if (mode === 'remove') {
                                var parent = el.parentElement;
                                el.remove();
                                el = parent || document.body;
                            }
                            return serializeElement(el);
                        } catch (_) {
                            return serializeElement(el);
                        }
                    },
                    startPicker: function() {
                        stopPicker();
                        var lastEl = null;
                        var box = ensureBox('__yuuka_picker_box');
                        var onMove = function(ev) {
                            var t = ev.touches && ev.touches[0];
                            if (!t) return;
                            ev.preventDefault();
                            ev.stopPropagation();
                            var el = pickTargetAt(t.clientX, t.clientY);
                            if (el) {
                                lastEl = el;
                                positionBox(box, el);
                            }
                        };
                        var onEnd = function(ev) {
                            ev.preventDefault();
                            ev.stopPropagation();
                            var el = lastEl;
                            if (!el && ev.changedTouches && ev.changedTouches[0]) {
                                el = pickTargetAt(ev.changedTouches[0].clientX, ev.changedTouches[0].clientY);
                            }
                            stopPicker();
                            if (el && window.__YuukaPluginBridge && window.__YuukaPluginBridge.onElementPicked) {
                                window.__YuukaPluginBridge.onElementPicked(serializeElement(el));
                            }
                        };
                        var onClick = function(ev) {
                            ev.preventDefault();
                            ev.stopPropagation();
                        };
                        pickerState = { onMove: onMove, onEnd: onEnd, onClick: onClick };
                        window.addEventListener('touchstart', onMove, { capture: true, passive: false });
                        window.addEventListener('touchmove', onMove, { capture: true, passive: false });
                        window.addEventListener('touchend', onEnd, { capture: true, passive: false });
                        window.addEventListener('click', onClick, { capture: true, passive: false });
                    },
                    stopPicker: stopPicker,
                    readStorage: function(kind) {
                        try {
                            var store = kind === 'session' ? window.sessionStorage : window.localStorage;
                            var rows = [];
                            for (var i = 0; i < store.length; i++) {
                                var k = store.key(i);
                                rows.push({ k: k, v: store.getItem(k) || '' });
                            }
                            rows.sort(function(a, b) { return a.k.localeCompare(b.k); });
                            return JSON.stringify(rows);
                        } catch (_) {
                            return '[]';
                        }
                    }
                };
            })();
            ${DevToolsRuntimeJs.AI_EXTENSION_JS}
        """.trimIndent()
    }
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
        val (kind, mimeType) = classifyMediaUrl(url) ?: return null
        val title = request.url?.lastPathSegment?.takeIf { it.isNotBlank() } ?: url
        val referer = request.requestHeaders?.entries
            ?.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value.orEmpty()
        onCandidateDetected(
            SniffedMediaCandidate(
                tabId = tabId,
                url = url,
                mimeType = mimeType,
                title = title,
                kind = kind,
                referer = referer,
            ),
        )
        return null
    }

    override fun documentEndJs(configJson: String): String = """
        $SCAN_MEDIA_JS
        setTimeout(function() { if (window.__yuukaScanMedia) window.__yuukaScanMedia(); }, 1500);
    """.trimIndent()

    companion object {
        private val VIDEO_EXTENSIONS = mapOf(
            "m3u8" to "application/vnd.apple.mpegurl",
            "mpd" to "application/dash+xml",
            "mp4" to "video/mp4",
            "webm" to "video/webm",
            "mov" to "video/quicktime",
            "mkv" to "video/x-matroska",
            "m4v" to "video/x-m4v",
        )
        private val AUDIO_EXTENSIONS = mapOf(
            "mp3" to "audio/mpeg",
            "m4a" to "audio/mp4",
            "aac" to "audio/aac",
            "flac" to "audio/flac",
            "ogg" to "audio/ogg",
            "opus" to "audio/opus",
            "wav" to "audio/wav",
            "weba" to "audio/webm",
        )
        private val IMAGE_EXTENSIONS = mapOf(
            "jpg" to "image/jpeg",
            "jpeg" to "image/jpeg",
            "png" to "image/png",
            "webp" to "image/webp",
            "gif" to "image/gif",
            "avif" to "image/avif",
            "bmp" to "image/bmp",
        )
        private val IGNORED_IMAGE_HINTS = listOf("favicon", "/pixel", "1x1", "spacer.gif", "blank.gif")

        fun classifyMediaUrl(url: String): Pair<SniffedMediaKind, String>? {
            val clean = url.substringBefore('?').substringBefore('#').lowercase(Locale.US)
            val dot = clean.lastIndexOf('.')
            if (dot < 0 || dot + 1 >= clean.length) return null
            val ext = clean.substring(dot + 1)
            VIDEO_EXTENSIONS[ext]?.let { return SniffedMediaKind.Video to it }
            AUDIO_EXTENSIONS[ext]?.let { return SniffedMediaKind.Audio to it }
            IMAGE_EXTENSIONS[ext]?.let { mime ->
                val lowerUrl = url.lowercase(Locale.US)
                if (IGNORED_IMAGE_HINTS.any { it in lowerUrl }) return null
                return SniffedMediaKind.Image to mime
            }
            return null
        }

        fun inferMediaMimeType(url: String): String? = classifyMediaUrl(url)?.second

        internal fun mediaExtension(url: String, mimeType: String, kind: SniffedMediaKind): String? {
            val extensions = when (kind) {
                SniffedMediaKind.Image -> IMAGE_EXTENSIONS
                SniffedMediaKind.Video -> VIDEO_EXTENSIONS
                SniffedMediaKind.Audio -> AUDIO_EXTENSIONS
            }
            val address = url.toHttpUrlOrNull()
            val format = address?.queryParameter("format")?.lowercase(Locale.US)
            if (format != null && format in extensions) return format
            val suffix = address?.pathSegments?.lastOrNull()?.substringAfterLast('.', "")?.lowercase(Locale.US)
            if (suffix != null && suffix in extensions) return suffix

            val type = if (url.startsWith("data:", ignoreCase = true)) {
                url.substringBefore(',').substringAfter(':')
            } else {
                mimeType
            }.substringBefore(';').trim().lowercase(Locale.US)
            return extensions.entries.firstOrNull { it.value == type }?.key
        }

        val SCAN_MEDIA_JS: String = """
            (function() {
                window.__yuukaScanMedia = function() {
                    var bridge = window.__YuukaPluginBridge;
                    if (!bridge || (!bridge.onMediaSniffedEx && !bridge.onMediaSniffed)) return 0;
                    var count = 0;
                    var emit = function(url, mime, title, kind, poster, w, h, dur) {
                        if (!url || (url.indexOf('http') !== 0 && url.indexOf('data:image/') !== 0)) return;
                        if (url.indexOf('data:image/') === 0 && url.length > 524288) return;
                        count++;
                        if (bridge.onMediaSniffedEx) {
                            bridge.onMediaSniffedEx(url, mime, title, kind, poster || '', w | 0, h | 0, dur | 0);
                        } else {
                            bridge.onMediaSniffed(url, mime, title);
                        }
                    };
                    var absUrl = function(raw) {
                        if (!raw) return '';
                        try { return new URL(raw, location.href).href; } catch (_) { return raw; }
                    };
                    var videos = document.querySelectorAll('video');
                    for (var i = 0; i < videos.length; i++) {
                        var v = videos[i];
                        var vSrc = absUrl(v.currentSrc || v.src || v.getAttribute('src') || '');
                        var poster = absUrl(v.poster || v.getAttribute('poster') || '');
                        var vDur = isFinite(v.duration) && v.duration > 0 ? Math.round(v.duration) : 0;
                        var vTitle = v.getAttribute('title') || document.title || '';
                        if (vSrc) emit(vSrc, v.getAttribute('type') || 'video/*', vTitle, 'video', poster, v.videoWidth || 0, v.videoHeight || 0, vDur);
                        var vSources = v.querySelectorAll('source');
                        for (var vs = 0; vs < vSources.length; vs++) {
                            var sEl = vSources[vs];
                            var sUrl = absUrl(sEl.src || sEl.getAttribute('src') || '');
                            if (sUrl) emit(sUrl, sEl.getAttribute('type') || 'video/*', vTitle, 'video', poster, v.videoWidth || 0, v.videoHeight || 0, vDur);
                        }
                    }
                    var audios = document.querySelectorAll('audio');
                    for (var a = 0; a < audios.length; a++) {
                        var au = audios[a];
                        var aSrc = absUrl(au.currentSrc || au.src || au.getAttribute('src') || '');
                        var aDur = isFinite(au.duration) && au.duration > 0 ? Math.round(au.duration) : 0;
                        var aTitle = au.getAttribute('title') || document.title || '';
                        if (aSrc) emit(aSrc, au.getAttribute('type') || 'audio/*', aTitle, 'audio', '', 0, 0, aDur);
                        var aSources = au.querySelectorAll('source');
                        for (var as = 0; as < aSources.length; as++) {
                            var asEl = aSources[as];
                            var asUrl = absUrl(asEl.src || asEl.getAttribute('src') || '');
                            if (asUrl) emit(asUrl, asEl.getAttribute('type') || 'audio/*', aTitle, 'audio', '', 0, 0, aDur);
                        }
                    }
                    var imgs = document.querySelectorAll('img');
                    for (var m = 0; m < imgs.length; m++) {
                        var im = imgs[m];
                        var iSrc = absUrl(im.currentSrc || im.src || im.getAttribute('src') || '');
                        if (!iSrc) continue;
                        var nw = im.naturalWidth || 0;
                        var nh = im.naturalHeight || 0;
                        var rw = im.clientWidth || 0;
                        var rh = im.clientHeight || 0;
                        if ((nw > 0 && nh > 0 && (nw < 64 || nh < 64)) || (nw === 0 && rw > 0 && rh > 0 && (rw < 48 || rh < 48))) continue;
                        var alt = (im.getAttribute('alt') || im.getAttribute('title') || '').trim();
                        emit(iSrc, 'image/*', alt, 'image', '', nw || rw, nh || rh, 0);
                    }
                    return count;
                };
                window.__yuukaScanMedia();
            })();
        """.trimIndent()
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

class AiTranslatePlugin : YuukaPlugin {
    override val id: String = PluginIds.AI_TRANSLATE
    override val iconKey: String = "language"
    override val hasSettings: Boolean = false
    override val defaultEnabled: Boolean = false
}

class AiSummaryPlugin : YuukaPlugin {
    override val id: String = PluginIds.AI_SUMMARY
    override val iconKey: String = "ai"
    override val hasSettings: Boolean = false
    override val defaultEnabled: Boolean = false
}

class AiAutofillPlugin : YuukaPlugin {
    override val id: String = PluginIds.AI_AUTOFILL
    override val iconKey: String = "profile"
    override val hasSettings: Boolean = true
    override val defaultEnabled: Boolean = false
}

class AiUserscriptPlugin : YuukaPlugin {
    override val id: String = PluginIds.AI_USERSCRIPT
    override val iconKey: String = "code"
    override val hasSettings: Boolean = false
    override val defaultEnabled: Boolean = false
}
