package com.github.gbandszxc.yuuka.ai

object DevToolsRuntimeJs {
    const val NETWORK_BUFFER_INIT_JS: String = """
        (function() {
            if (window.__yuukaDevToolsNet) return;
            var MAX_ENTRIES = 30;
            var MAX_BODY_CHARS = 131072;
            var MAX_TOTAL_CHARS = 2000000;
            var seq = 0;
            var totalChars = 0;
            var entries = [];
            var byId = Object.create(null);

            var clampBody = function(raw) {
                if (raw === undefined || raw === null) {
                    return { text: '', truncated: false };
                }
                var str;
                try {
                    str = typeof raw === 'string' ? raw : String(raw);
                } catch (_) {
                    return { text: '', truncated: false };
                }
                if (str.length > MAX_BODY_CHARS) {
                    return { text: str.slice(0, MAX_BODY_CHARS), truncated: true };
                }
                return { text: str, truncated: false };
            };

            var toMeta = function(entry) {
                return {
                    id: entry.id,
                    reqLen: entry.reqLen,
                    respLen: entry.respLen,
                    reqTruncated: entry.reqTruncated,
                    respTruncated: entry.respTruncated
                };
            };

            window.__yuukaDevToolsNet = {
                record: function(reqBody, respBody) {
                    seq += 1;
                    var id = 'n' + seq;
                    var req = clampBody(reqBody);
                    var resp = clampBody(respBody);
                    var size = req.text.length + resp.text.length;
                    var entry = {
                        id: id,
                        req: req.text,
                        resp: resp.text,
                        reqLen: req.text.length,
                        respLen: resp.text.length,
                        reqTruncated: req.truncated,
                        respTruncated: resp.truncated,
                        size: size
                    };
                    entries.push(entry);
                    byId[id] = entry;
                    totalChars += size;
                    while (entries.length > 0 && (entries.length > MAX_ENTRIES || totalChars > MAX_TOTAL_CHARS)) {
                        var oldest = entries.shift();
                        totalChars -= oldest.size;
                        delete byId[oldest.id];
                    }
                    return id;
                },
                get: function(id, part) {
                    var entry = byId[id];
                    if (!entry) return null;
                    return part === 'request' ? entry.req : entry.resp;
                },
                meta: function(id) {
                    var entry = byId[id];
                    return entry ? toMeta(entry) : null;
                },
                list: function() {
                    return entries.map(toMeta);
                }
            };
        })();
    """

    const val AI_EXTENSION_JS: String = """
        (function() {
            if (window.__yuukaDevToolsAi) return;

            var SKIP_TAGS = { SCRIPT: 1, STYLE: 1, NOSCRIPT: 1, SVG: 1 };
            var KEY_ATTRS = ['href', 'src', 'type', 'role', 'name', 'disabled', 'aria-label', 'data-testid', 'placeholder'];
            var SEARCH_ATTRS = ['id', 'class', 'aria-label', 'placeholder', 'title', 'href', 'src', 'data-testid'];
            var DEFAULT_STYLES = [
                'display', 'position', 'visibility', 'opacity', 'overflow', 'zIndex',
                'pointerEvents', 'width', 'height', 'margin', 'padding', 'color',
                'backgroundColor', 'fontSize', 'flexDirection', 'gridTemplateColumns'
            ];

            var clampInt = function(val, fallback, minVal, maxVal) {
                var n = parseInt(val, 10);
                if (isNaN(n)) return fallback;
                if (n < minVal) return minVal;
                if (n > maxVal) return maxVal;
                return n;
            };

            var truncate = function(val, limit) {
                if (val === undefined || val === null) return '';
                var s = String(val);
                return s.length > limit ? s.slice(0, limit) + '…' : s;
            };

            var escapeIdent = function(s) {
                if (window.CSS && CSS.escape) return CSS.escape(s);
                return String(s).replace(/([^\w-])/g, '\\' + '\x241');
            };

            var formatNode = function(el) {
                if (!el || el.nodeType !== 1) return '';
                var tag = (el.tagName || '').toLowerCase();
                var id = el.id ? '#' + el.id : '';
                var cls = '';
                if (typeof el.className === 'string' && el.className.trim()) {
                    cls = '.' + el.className.trim().split(/\s+/).slice(0, 3).join('.');
                }
                return '<' + tag + id + cls + '>';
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
                        var siblings = Array.prototype.filter.call(parent.children, function(c) {
                            return c.tagName === cur.tagName;
                        });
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

            var getRect = function(el) {
                try {
                    var r = el.getBoundingClientRect();
                    return {
                        x: Math.round(r.left),
                        y: Math.round(r.top),
                        w: Math.round(r.width),
                        h: Math.round(r.height)
                    };
                } catch (_) {
                    return { x: 0, y: 0, w: 0, h: 0 };
                }
            };

            var isVisible = function(el, rect) {
                try {
                    var r = rect || getRect(el);
                    if (r.w <= 0 || r.h <= 0) return false;
                    var cs = window.getComputedStyle(el);
                    if (!cs) return true;
                    return cs.display !== 'none' && cs.visibility !== 'hidden' && parseFloat(cs.opacity) !== 0;
                } catch (_) {
                    return false;
                }
            };

            var directText = function(el, limit) {
                var out = '';
                var nodes = el.childNodes;
                for (var i = 0; i < nodes.length; i++) {
                    if (nodes[i].nodeType === 3) {
                        var t = nodes[i].nodeValue;
                        if (t) out += t + ' ';
                    }
                    if (out.length > limit + 32) break;
                }
                return truncate(out.replace(/\s+/g, ' ').trim(), limit);
            };

            var pickAttrs = function(el, names, valueLimit) {
                var attrs = {};
                var count = 0;
                for (var i = 0; i < names.length; i++) {
                    var name = names[i];
                    if (el.hasAttribute && el.hasAttribute(name)) {
                        attrs[name] = truncate(el.getAttribute(name) || '', valueLimit);
                        count += 1;
                    }
                }
                return count > 0 ? attrs : undefined;
            };

            var resolveElement = function(selector) {
                if (selector && String(selector).trim()) {
                    return document.querySelector(String(selector));
                }
                return window.$0 || document.body;
            };

            var countLines = function(text) {
                if (!text) return 0;
                var n = 1;
                for (var i = 0; i < text.length; i++) {
                    if (text.charCodeAt(i) === 10) n += 1;
                }
                return n;
            };

            var readCookieNames = function() {
                try {
                    var raw = document.cookie || '';
                    if (!raw.trim()) return { total: 0, items: [] };
                    var parts = raw.split(';');
                    var names = [];
                    for (var i = 0; i < parts.length; i++) {
                        var seg = parts[i].trim();
                        if (!seg) continue;
                        var eq = seg.indexOf('=');
                        names.push(eq >= 0 ? seg.slice(0, eq).trim() : seg);
                    }
                    return { total: names.length, items: names.slice(0, 80) };
                } catch (_) {
                    return { total: 0, items: [] };
                }
            };

            var readStorageKeys = function(kind) {
                try {
                    var store = kind === 'session' ? window.sessionStorage : window.localStorage;
                    var keys = [];
                    for (var i = 0; i < store.length; i++) {
                        keys.push(store.key(i));
                    }
                    keys.sort();
                    return { total: keys.length, items: keys.slice(0, 80) };
                } catch (_) {
                    return { total: 0, items: [] };
                }
            };

            var formatValue = function(arg) {
                if (arg === undefined) return 'undefined';
                if (arg === null) return 'null';
                if (typeof arg === 'string') return arg;
                if (arg instanceof Error) return arg.stack || (arg.name + ': ' + arg.message);
                if (typeof Element !== 'undefined' && arg instanceof Element) return formatNode(arg);
                if ((typeof NodeList !== 'undefined' && arg instanceof NodeList) ||
                    (typeof HTMLCollection !== 'undefined' && arg instanceof HTMLCollection)) {
                    var preview = Array.prototype.slice.call(arg, 0, 8).map(formatValue).join(', ');
                    return 'NodeList(' + arg.length + ') [' + preview + ']';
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
                } catch (_) {
                    try { return String(arg); } catch (__) { return '[Unserializable]'; }
                }
            };

            var camelToKebab = function(prop) {
                return String(prop).replace(/([A-Z])/g, function(_, ch) {
                    return '-' + ch.toLowerCase();
                });
            };

            var isInsideSkipped = function(el) {
                var cur = el.parentElement;
                while (cur && cur !== document.documentElement) {
                    if (SKIP_TAGS[(cur.tagName || '').toUpperCase()]) return true;
                    cur = cur.parentElement;
                }
                return false;
            };

            var matchesTextQuery = function(el, needle, useSubtreeText) {
                var dt = directText(el, 2000).toLowerCase();
                if (dt && dt.indexOf(needle) >= 0) return true;
                for (var i = 0; i < SEARCH_ATTRS.length; i++) {
                    var attr = el.getAttribute && el.getAttribute(SEARCH_ATTRS[i]);
                    if (attr && String(attr).toLowerCase().indexOf(needle) >= 0) return true;
                }
                if (useSubtreeText) {
                    var txt = String(el.innerText || el.textContent || '').slice(0, 4000).toLowerCase();
                    if (txt.indexOf(needle) >= 0) return true;
                }
                return false;
            };

            var flashTimer = null;
            var fallbackHighlight = function(selector) {
                try {
                    var el = selector ? document.querySelector(selector) : window.$0;
                    if (!el || el.nodeType !== 1) return false;
                    el.scrollIntoView({ behavior: 'smooth', block: 'center' });
                    var box = document.getElementById('__yuuka_ai_flash_box');
                    if (!box) {
                        box = document.createElement('div');
                        box.id = '__yuuka_ai_flash_box';
                        box.style.cssText = 'position:fixed;pointer-events:none;z-index:2147483646;border:2px solid #2563EB;background:rgba(37,99,235,0.18);border-radius:4px;box-sizing:border-box;';
                        (document.documentElement || document.body).appendChild(box);
                    }
                    var r = el.getBoundingClientRect();
                    box.style.display = 'block';
                    box.style.left = r.left + 'px';
                    box.style.top = r.top + 'px';
                    box.style.width = Math.max(2, r.width) + 'px';
                    box.style.height = Math.max(2, r.height) + 'px';
                    if (flashTimer) clearTimeout(flashTimer);
                    flashTimer = setTimeout(function() { box.style.display = 'none'; }, 1500);
                    return true;
                } catch (_) {
                    return false;
                }
            };

            var buildGrepText = function(text, grep) {
                var re = null;
                var literal = null;
                if (grep.length >= 2 && grep.charAt(0) === '/') {
                    var lastSlash = grep.lastIndexOf('/');
                    if (lastSlash > 0) {
                        var pattern = grep.slice(1, lastSlash);
                        var rawFlags = grep.slice(lastSlash + 1);
                        var safeFlags = '';
                        if (rawFlags.indexOf('i') >= 0) safeFlags += 'i';
                        if (rawFlags.indexOf('m') >= 0) safeFlags += 'm';
                        try {
                            re = new RegExp(pattern, safeFlags);
                        } catch (e) {
                            return { error: 'invalid_regex', message: String(e && e.message ? e.message : e) };
                        }
                    }
                }
                if (!re) literal = grep.toLowerCase();

                var lines = text.split(/\r?\n/);
                var matches = [];
                for (var i = 0; i < lines.length; i++) {
                    var hit = re ? re.test(lines[i]) : (lines[i].toLowerCase().indexOf(literal) >= 0);
                    if (hit) matches.push(i);
                }
                var ranges = [];
                for (var m = 0; m < matches.length; m++) {
                    var start = Math.max(0, matches[m] - 1);
                    var end = Math.min(lines.length - 1, matches[m] + 1);
                    if (ranges.length > 0 && start <= ranges[ranges.length - 1][1] + 1) {
                        if (end > ranges[ranges.length - 1][1]) ranges[ranges.length - 1][1] = end;
                    } else {
                        ranges.push([start, end]);
                    }
                }
                var blocks = [];
                for (var r = 0; r < ranges.length; r++) {
                    var block = [];
                    for (var ln = ranges[r][0]; ln <= ranges[r][1]; ln++) {
                        block.push((ln + 1) + ': ' + lines[ln]);
                    }
                    blocks.push(block.join('\n'));
                }
                return {
                    totalLines: lines.length,
                    matchedLines: matches.length,
                    text: blocks.join('\n---\n')
                };
            };

            window.__yuukaDevToolsAi = {
                pageOverview: function() {
                    var selected = null;
                    if (window.$0 && window.$0.nodeType === 1) {
                        var sr = getRect(window.$0);
                        selected = {
                            label: formatNode(window.$0),
                            selector: buildSelector(window.$0),
                            w: sr.w,
                            h: sr.h
                        };
                    }
                    var scripts = document.scripts || [];
                    var inlineCount = 0;
                    for (var i = 0; i < scripts.length; i++) {
                        if (!scripts[i].src) inlineCount += 1;
                    }
                    var docEl = document.documentElement;
                    var body = document.body;
                    var scrollH = Math.max(
                        docEl ? docEl.scrollHeight : 0,
                        body ? body.scrollHeight : 0
                    );
                    return JSON.stringify({
                        url: location.href,
                        title: document.title || '',
                        readyState: document.readyState || '',
                        viewport: {
                            w: window.innerWidth || 0,
                            h: window.innerHeight || 0,
                            dpr: window.devicePixelRatio || 1,
                            scrollX: Math.round(window.scrollX || window.pageXOffset || 0),
                            scrollY: Math.round(window.scrollY || window.pageYOffset || 0),
                            scrollH: Math.round(scrollH)
                        },
                        selected: selected,
                        domNodes: document.getElementsByTagName('*').length,
                        cookieNames: readCookieNames(),
                        localStorageKeys: readStorageKeys('local'),
                        sessionStorageKeys: readStorageKeys('session'),
                        inlineScripts: inlineCount,
                        frames: document.querySelectorAll('iframe, frame').length
                    });
                },

                domTree: function(selector, maxDepth, maxChildren) {
                    var depthLimit = clampInt(maxDepth, 3, 1, 6);
                    var childLimit = clampInt(maxChildren, 18, 1, 40);
                    var root;
                    try {
                        root = resolveElement(selector);
                    } catch (e) {
                        return JSON.stringify({ error: 'invalid_selector', message: String(e && e.message ? e.message : e) });
                    }
                    if (!root || root.nodeType !== 1) {
                        return JSON.stringify({ error: 'element_not_found' });
                    }
                    var walk = function(el, depth) {
                        var rect = getRect(el);
                        var tagUpper = (el.tagName || '').toUpperCase();
                        var totalChildren = el.children ? el.children.length : 0;
                        var node = {
                            tag: tagUpper.toLowerCase(),
                            id: el.id || '',
                            cls: typeof el.className === 'string' ? truncate(el.className.trim(), 80) : '',
                            selector: buildSelector(el),
                            text: SKIP_TAGS[tagUpper] ? '' : directText(el, 120),
                            rect: rect,
                            visible: isVisible(el, rect),
                            childCount: totalChildren,
                            truncatedChildren: 0,
                            children: []
                        };
                        var attrs = pickAttrs(el, KEY_ATTRS, 200);
                        if (attrs) node.attrs = attrs;
                        if (SKIP_TAGS[tagUpper]) return node;
                        if (depth >= depthLimit) {
                            node.truncatedChildren = totalChildren;
                            return node;
                        }
                        var take = Math.min(totalChildren, childLimit);
                        for (var i = 0; i < take; i++) {
                            node.children.push(walk(el.children[i], depth + 1));
                        }
                        node.truncatedChildren = totalChildren - take;
                        return node;
                    };
                    return JSON.stringify(walk(root, 0));
                },

                domSearch: function(selector, textQuery, offset, limit) {
                    var safeOffset = Math.max(0, parseInt(offset, 10) || 0);
                    var safeLimit = clampInt(limit, 20, 1, 50);
                    var hasSelector = Boolean(selector && String(selector).trim());
                    var needle = textQuery ? String(textQuery).trim().toLowerCase() : '';
                    var list;
                    try {
                        if (hasSelector) {
                            list = document.querySelectorAll(String(selector));
                        } else {
                            list = document.body ? document.body.getElementsByTagName('*') : [];
                        }
                    } catch (e) {
                        return JSON.stringify({ error: 'invalid_selector', message: String(e && e.message ? e.message : e) });
                    }
                    var matched = [];
                    for (var i = 0; i < list.length; i++) {
                        var el = list[i];
                        if (!el || el.nodeType !== 1) continue;
                        if (!hasSelector) {
                            if (SKIP_TAGS[(el.tagName || '').toUpperCase()] || isInsideSkipped(el)) continue;
                        }
                        if (needle) {
                            var useSubtree = hasSelector || !el.children || el.children.length === 0;
                            if (!matchesTextQuery(el, needle, useSubtree)) continue;
                        }
                        matched.push(el);
                    }
                    var page = matched.slice(safeOffset, safeOffset + safeLimit).map(function(el) {
                        var rect = getRect(el);
                        return {
                            selector: buildSelector(el),
                            label: formatNode(el),
                            visible: isVisible(el, rect),
                            rect: rect,
                            textPreview: truncate(String(el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim(), 160)
                        };
                    });
                    return JSON.stringify({
                        total: matched.length,
                        offset: safeOffset,
                        limit: safeLimit,
                        hasMore: safeOffset + page.length < matched.length,
                        items: page
                    });
                },

                domDetail: function(selector, stylePropsJson) {
                    var el;
                    try {
                        el = resolveElement(selector);
                    } catch (e) {
                        return JSON.stringify({ error: 'invalid_selector', message: String(e && e.message ? e.message : e) });
                    }
                    if (!el || el.nodeType !== 1) {
                        return JSON.stringify({ error: 'element_not_found' });
                    }
                    var rect = getRect(el);
                    var cs = window.getComputedStyle(el);
                    var props = DEFAULT_STYLES.slice();
                    if (stylePropsJson && String(stylePropsJson).trim()) {
                        try {
                            var extra = JSON.parse(String(stylePropsJson));
                            if (Array.isArray(extra)) {
                                for (var eIdx = 0; eIdx < extra.length; eIdx++) {
                                    var p = String(extra[eIdx] || '').trim();
                                    if (p && props.indexOf(p) < 0) props.push(p);
                                }
                            }
                        } catch (_) {}
                    }
                    var styles = {};
                    if (cs) {
                        for (var sIdx = 0; sIdx < props.length; sIdx++) {
                            var propName = props[sIdx];
                            var val = propName.indexOf('-') >= 0
                                ? cs.getPropertyValue(propName)
                                : (cs[propName] !== undefined ? cs[propName] : cs.getPropertyValue(camelToKebab(propName)));
                            if (val !== undefined && val !== null) styles[propName] = String(val);
                        }
                    }
                    var attrs = [];
                    for (var a = 0; a < Math.min(el.attributes.length, 50); a++) {
                        attrs.push({ k: el.attributes[a].name, v: truncate(el.attributes[a].value, 500) });
                    }
                    var path = [];
                    var anc = el;
                    while (anc && anc.nodeType === 1 && path.length < 10) {
                        path.unshift({ label: formatNode(anc), selector: buildSelector(anc) });
                        if ((anc.tagName || '').toLowerCase() === 'html') break;
                        anc = anc.parentElement;
                    }
                    var children = [];
                    var totalChildren = el.children ? el.children.length : 0;
                    for (var c = 0; c < Math.min(totalChildren, 30); c++) {
                        children.push({ label: formatNode(el.children[c]), selector: buildSelector(el.children[c]) });
                    }
                    return JSON.stringify({
                        selector: buildSelector(el),
                        label: formatNode(el),
                        rect: rect,
                        visible: isVisible(el, rect),
                        path: path,
                        attrs: attrs,
                        childCount: totalChildren,
                        children: children,
                        textPreview: truncate(String(el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim(), 1000),
                        outerHtmlLength: (el.outerHTML || '').length,
                        styles: styles
                    });
                },

                readSlice: function(target, keyOrSelector, part, offset, limit, grep) {
                    var safeOffset = Math.max(0, parseInt(offset, 10) || 0);
                    var safeLimit = clampInt(limit, 4000, 200, 10000);
                    var key = keyOrSelector === undefined || keyOrSelector === null ? '' : String(keyOrSelector).trim();
                    var grepStr = grep === undefined || grep === null ? '' : String(grep);
                    var content = '';
                    var srcTruncated = false;

                    if (target === 'element_html') {
                        var el;
                        try {
                            el = resolveElement(key);
                        } catch (e) {
                            return JSON.stringify({ error: 'invalid_selector', message: String(e && e.message ? e.message : e) });
                        }
                        if (!el || el.nodeType !== 1) return JSON.stringify({ error: 'element_not_found' });
                        content = el.outerHTML || '';
                    } else if (target === 'page_source') {
                        var dt = document.doctype ? ('<!DOCTYPE ' + document.doctype.name + '>\n') : '';
                        content = dt + (document.documentElement ? document.documentElement.outerHTML : '');
                    } else if (target === 'network_body') {
                        if (!window.__yuukaDevToolsNet) return JSON.stringify({ error: 'not_in_buffer' });
                        var netPart = part === 'request' ? 'request' : 'response';
                        var body = window.__yuukaDevToolsNet.get(key, netPart);
                        if (body === null || body === undefined) return JSON.stringify({ error: 'not_in_buffer' });
                        content = body;
                        var meta = window.__yuukaDevToolsNet.meta(key);
                        if (meta) srcTruncated = netPart === 'request' ? Boolean(meta.reqTruncated) : Boolean(meta.respTruncated);
                    } else if (target === 'inline_script') {
                        var scripts = document.scripts || [];
                        if (!key || key === 'list') {
                            var listLimit = Math.min(safeLimit, 100);
                            var allScripts = [];
                            for (var i = 0; i < scripts.length; i++) {
                                var sc = scripts[i];
                                allScripts.push({
                                    index: i,
                                    src: sc.src || '',
                                    type: sc.type || '',
                                    length: sc.textContent ? sc.textContent.length : 0
                                });
                            }
                            var sliced = allScripts.slice(safeOffset, safeOffset + listLimit);
                            return JSON.stringify({
                                mode: 'list',
                                total: allScripts.length,
                                offset: safeOffset,
                                limit: listLimit,
                                hasMore: safeOffset + sliced.length < allScripts.length,
                                items: sliced
                            });
                        }
                        var idx = parseInt(key, 10);
                        if (isNaN(idx) || idx < 0 || idx >= scripts.length) {
                            return JSON.stringify({ error: 'script_not_found' });
                        }
                        content = scripts[idx].textContent || '';
                    } else {
                        return JSON.stringify({ error: 'unknown_target' });
                    }

                    if (grepStr.trim()) {
                        var grepRes = buildGrepText(content, grepStr.trim());
                        if (grepRes.error) return JSON.stringify(grepRes);
                        var gStart = Math.min(safeOffset, grepRes.text.length);
                        var gEnd = Math.min(grepRes.text.length, gStart + safeLimit);
                        return JSON.stringify({
                            mode: 'grep',
                            totalChars: content.length,
                            totalLines: grepRes.totalLines,
                            matchedLines: grepRes.matchedLines,
                            matchedChars: grepRes.text.length,
                            offset: safeOffset,
                            limit: safeLimit,
                            hasMore: gEnd < grepRes.text.length,
                            nextOffset: gEnd,
                            content: grepRes.text.slice(gStart, gEnd),
                            sourceTruncated: srcTruncated
                        });
                    }

                    var start = Math.min(safeOffset, content.length);
                    var end = Math.min(content.length, start + safeLimit);
                    return JSON.stringify({
                        mode: 'slice',
                        totalChars: content.length,
                        totalLines: countLines(content),
                        offset: safeOffset,
                        limit: safeLimit,
                        hasMore: end < content.length,
                        nextOffset: end,
                        content: content.slice(start, end),
                        sourceTruncated: srcTruncated
                    });
                },

                readStorage: function(kind, query, key, offset, limit) {
                    var safeOffset = Math.max(0, parseInt(offset, 10) || 0);
                    var safeLimit = clampInt(limit, 30, 1, 100);
                    var exactKey = key === undefined || key === null ? '' : String(key);
                    var needle = query ? String(query).toLowerCase() : '';
                    try {
                        var store = kind === 'session' ? window.sessionStorage : window.localStorage;
                        var rows = [];
                        for (var i = 0; i < store.length; i++) {
                            var k = store.key(i);
                            var v = store.getItem(k);
                            if (v === null || v === undefined) v = '';
                            if (exactKey) {
                                if (k !== exactKey) continue;
                            } else if (needle) {
                                if (k.toLowerCase().indexOf(needle) < 0 && v.toLowerCase().indexOf(needle) < 0) continue;
                            }
                            rows.push({ k: k, v: v });
                        }
                        rows.sort(function(a, b) { return a.k.localeCompare(b.k); });
                        var page = rows.slice(safeOffset, safeOffset + safeLimit);
                        return JSON.stringify({
                            total: rows.length,
                            offset: safeOffset,
                            limit: safeLimit,
                            hasMore: safeOffset + page.length < rows.length,
                            items: page
                        });
                    } catch (e) {
                        return JSON.stringify({ error: 'storage_unavailable', message: String(e && e.message ? e.message : e) });
                    }
                },

                listImages: function(offset, limit) {
                    var safeOffset = Math.max(0, parseInt(offset, 10) || 0);
                    var safeLimit = clampInt(limit, 20, 1, 50);
                    var seen = new Set();
                    var items = [];
                    var pushItem = function(el, kind, url, naturalW, naturalH, alt) {
                        var rect = getRect(el);
                        if (!isVisible(el, rect)) return;
                        if (rect.w < 16 || rect.h < 16) return;
                        var selector = buildSelector(el);
                        var dedupeKey = selector + '|' + (url || '').slice(0, 160);
                        if (seen.has(dedupeKey)) return;
                        seen.add(dedupeKey);
                        items.push({
                            selector: selector,
                            tag: (el.tagName || '').toLowerCase(),
                            kind: kind,
                            alt: truncate(alt || '', 120),
                            url: truncate(url || '', 300),
                            naturalW: naturalW || rect.w,
                            naturalH: naturalH || rect.h,
                            rect: rect
                        });
                    };

                    var imgs = document.querySelectorAll('img');
                    for (var i = 0; i < imgs.length; i++) {
                        var im = imgs[i];
                        pushItem(im, 'img', im.currentSrc || im.src || '', im.naturalWidth || 0, im.naturalHeight || 0, im.alt || im.title || '');
                    }
                    var svgs = document.querySelectorAll('svg');
                    for (var s = 0; s < svgs.length; s++) {
                        var sv = svgs[s];
                        var sr = getRect(sv);
                        if (sr.w >= 16 && sr.h >= 16) {
                            pushItem(sv, 'svg', '', sr.w, sr.h, sv.getAttribute('aria-label') || '');
                        }
                    }
                    var canvases = document.querySelectorAll('canvas');
                    for (var c = 0; c < canvases.length; c++) {
                        var cv = canvases[c];
                        pushItem(cv, 'canvas', '', cv.width || 0, cv.height || 0, cv.getAttribute('aria-label') || '');
                    }
                    if (items.length < safeOffset + safeLimit + 20) {
                        var allEls = document.body ? document.body.getElementsByTagName('*') : [];
                        var scanCap = Math.min(allEls.length, 600);
                        for (var b = 0; b < scanCap; b++) {
                            var be = allEls[b];
                            var tag = (be.tagName || '').toUpperCase();
                            if (tag === 'IMG' || tag === 'SVG' || tag === 'CANVAS' || SKIP_TAGS[tag]) continue;
                            var cs = window.getComputedStyle(be);
                            var bg = cs ? cs.backgroundImage : '';
                            if (!bg || bg === 'none' || bg.indexOf('url(') < 0) continue;
                            var m = bg.match(/url\(["']?([^"')]+)["']?\)/i);
                            if (m && m[1]) {
                                pushItem(be, 'background', m[1], 0, 0, be.getAttribute('aria-label') || '');
                            }
                        }
                    }
                    var page = items.slice(safeOffset, safeOffset + safeLimit);
                    return JSON.stringify({
                        total: items.length,
                        offset: safeOffset,
                        limit: safeLimit,
                        hasMore: safeOffset + page.length < items.length,
                        items: page
                    });
                },

                inspectImageTarget: function(selector) {
                    var el;
                    try {
                        el = resolveElement(selector);
                    } catch (e) {
                        return JSON.stringify({ error: 'invalid_selector', message: String(e && e.message ? e.message : e) });
                    }
                    if (!el || el.nodeType !== 1) {
                        return JSON.stringify({ error: 'element_not_found' });
                    }
                    var tag = (el.tagName || '').toLowerCase();
                    var rect = getRect(el);
                    var vp = { w: window.innerWidth || 0, h: window.innerHeight || 0 };
                    var result = {
                        kind: tag === 'img' ? 'img' : (tag === 'svg' ? 'svg' : (tag === 'canvas' ? 'canvas' : 'background')),
                        selector: buildSelector(el),
                        alt: truncate(el.getAttribute('alt') || el.getAttribute('aria-label') || el.getAttribute('title') || '', 120),
                        url: '',
                        rect: rect,
                        viewport: vp
                    };
                    if (tag === 'img') {
                        result.url = el.currentSrc || el.src || '';
                    } else if (tag === 'canvas') {
                        try {
                            var maxEdge = 1280;
                            var cw = el.width || rect.w || 0;
                            var ch = el.height || rect.h || 0;
                            if (cw > 0 && ch > 0) {
                                var scale = Math.min(1, maxEdge / Math.max(cw, ch));
                                if (scale < 1) {
                                    var off = document.createElement('canvas');
                                    off.width = Math.max(1, Math.round(cw * scale));
                                    off.height = Math.max(1, Math.round(ch * scale));
                                    off.getContext('2d').drawImage(el, 0, 0, off.width, off.height);
                                    result.dataUrl = off.toDataURL('image/png');
                                } else {
                                    result.dataUrl = el.toDataURL('image/png');
                                }
                            }
                        } catch (_) {
                            result.tainted = true;
                        }
                    } else if (tag !== 'svg') {
                        var cs = window.getComputedStyle(el);
                        var bg = cs ? cs.backgroundImage : '';
                        var m = bg && bg.match(/url\(["']?([^"')]+)["']?\)/i);
                        if (m && m[1]) result.url = m[1];
                    }
                    return JSON.stringify(result);
                },

                elementViewportRect: function(selector, scrollIntoView) {
                    var el;
                    try {
                        el = resolveElement(selector);
                    } catch (e) {
                        return JSON.stringify({ found: false, error: 'invalid_selector', message: String(e && e.message ? e.message : e) });
                    }
                    if (!el || el.nodeType !== 1) {
                        return JSON.stringify({ found: false, error: 'element_not_found' });
                    }
                    if (scrollIntoView) {
                        try { el.scrollIntoView({ behavior: 'instant', block: 'center', inline: 'nearest' }); } catch (_) {
                            try { el.scrollIntoView(true); } catch (__) {}
                        }
                    }
                    return JSON.stringify({
                        found: true,
                        selector: buildSelector(el),
                        rect: getRect(el),
                        viewport: { w: window.innerWidth || 0, h: window.innerHeight || 0 }
                    });
                },

                resolveBlobImage: function(blobUrl, maxEdge) {
                    var limit = clampInt(maxEdge, 1280, 128, 2048);
                    return new Promise(function(resolve) {
                        var fail = function(msg) { resolve({ ok: false, error: String(msg || 'blob_read_failed') }); };
                        var drawImg = function(img) {
                            try {
                                var w = img.naturalWidth || img.width || 0;
                                var h = img.naturalHeight || img.height || 0;
                                if (w <= 0 || h <= 0) return fail('empty_image');
                                var scale = Math.min(1, limit / Math.max(w, h));
                                var c = document.createElement('canvas');
                                c.width = Math.max(1, Math.round(w * scale));
                                c.height = Math.max(1, Math.round(h * scale));
                                c.getContext('2d').drawImage(img, 0, 0, c.width, c.height);
                                resolve({ ok: true, dataUrl: c.toDataURL('image/png'), width: c.width, height: c.height });
                            } catch (e) {
                                fail(e && e.message ? e.message : 'canvas_export_failed');
                            }
                        };
                        var existing = null;
                        for (var i = 0; i < document.images.length; i++) {
                            var candidate = document.images[i];
                            if ((candidate.currentSrc || candidate.src) === blobUrl && candidate.complete && candidate.naturalWidth > 0) {
                                existing = candidate;
                                break;
                            }
                        }
                        if (existing) {
                            drawImg(existing);
                            return;
                        }
                        fetch(blobUrl).then(function(r) { return r.blob(); }).then(function(b) {
                            var fr = new FileReader();
                            fr.onload = function() { resolve({ ok: true, dataUrl: String(fr.result || '') }); };
                            fr.onerror = function() { fail('file_reader_error'); };
                            fr.readAsDataURL(b);
                        }).catch(function(e) { fail(e && e.message ? e.message : 'fetch_blob_failed'); });
                    });
                },

                resolveBlobImageAsync: function(token, blobUrl, maxEdge) {
                    var done = false;
                    var finish = function(payload) {
                        if (done) return;
                        done = true;
                        if (timer) { clearTimeout(timer); timer = null; }
                        try {
                            if (window.__YuukaPluginBridge && window.__YuukaPluginBridge.onAiEvalResult) {
                                var encoded = JSON.stringify(payload);
                                if (encoded.length > 6000000) {
                                    encoded = JSON.stringify({ ok: false, error: 'blob_too_large' });
                                }
                                window.__YuukaPluginBridge.onAiEvalResult(String(token), encoded);
                            }
                        } catch (_) {}
                    };
                    var timer = setTimeout(function() {
                        finish({ ok: false, error: 'blob_timeout' });
                    }, 8000);
                    this.resolveBlobImage(blobUrl, maxEdge).then(finish, function(e) {
                        finish({ ok: false, error: String(e && e.message ? e.message : 'blob_read_failed') });
                    });
                    return 'scheduled';
                },

                highlightSelector: function(selector) {
                    if (window.__yuukaDevTools && typeof window.__yuukaDevTools.highlightSelector === 'function') {
                        return Boolean(window.__yuukaDevTools.highlightSelector(selector));
                    }
                    return fallbackHighlight(selector);
                },

                evalAsync: function(token, code, timeoutMs) {
                    var ms = Math.max(100, Math.min(30000, parseInt(timeoutMs, 10) || 5000));
                    var done = false;
                    var timer = null;
                    var report = function(ok, value) {
                        if (done) return;
                        done = true;
                        if (timer) {
                            clearTimeout(timer);
                            timer = null;
                        }
                        var formatted = formatValue(value);
                        if (formatted.length > 10000) {
                            formatted = formatted.slice(0, 10000) + '\n…[truncated from ' + formatted.length + ' chars]';
                        }
                        try {
                            if (window.__YuukaPluginBridge && window.__YuukaPluginBridge.onAiEvalResult) {
                                window.__YuukaPluginBridge.onAiEvalResult(String(token), JSON.stringify({ ok: Boolean(ok), value: formatted }));
                            }
                        } catch (_) {}
                    };
                    timer = setTimeout(function() {
                        report(false, 'Timeout after ' + ms + 'ms');
                    }, ms);
                    try {
                        var makeRunner = function(src) {
                            return new Function('$0', '$', '$$', 'return (async function($0, $, $$) {\n' + src + '\n})($0, $, $$);');
                        };
                        var runner;
                        try {
                            runner = makeRunner('return (\n' + code + '\n);');
                        } catch (err) {
                            if (err instanceof SyntaxError) {
                                runner = makeRunner(code);
                            } else {
                                throw err;
                            }
                        }
                        var q1 = function(s) { return document.querySelector(s); };
                        var qAll = function(s) { return Array.prototype.slice.call(document.querySelectorAll(s)); };
                        Promise.resolve(runner(window.$0 || null, q1, qAll)).then(
                            function(res) { report(true, res); },
                            function(rej) { report(false, rej); }
                        );
                    } catch (err) {
                        report(false, err);
                    }
                    return 'scheduled';
                }
            };
        })();
    """
}
