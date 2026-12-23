package com.github.gbandszxc.yuuka.ai.summary

import org.json.JSONObject
import org.json.JSONTokener

object PageSummaryJs {
    const val DEFAULT_MAX_CHARS = SummaryBudget.DEFAULT_MAX_CHARS
    private val ANCHOR_ID_REGEX = Regex("""^s\d+$""", RegexOption.IGNORE_CASE)

    val RUNTIME_JS: String = """
        (function() {
            var OVERLAY_ID = '__yuuka_summary_highlight__';
            var state = window.__yuukaSummaryState || { timer: null, raf: null, fadeTimer: null };
            window.__yuukaSummaryState = state;

            var clearHighlight = function() {
                if (state.timer) { clearTimeout(state.timer); state.timer = null; }
                if (state.fadeTimer) { clearTimeout(state.fadeTimer); state.fadeTimer = null; }
                if (state.raf) { cancelAnimationFrame(state.raf); state.raf = null; }
                var prev = document.getElementById(OVERLAY_ID);
                if (prev && prev.parentNode) prev.parentNode.removeChild(prev);
            };

            var SKIP_TAGS = {
                SCRIPT: 1, STYLE: 1, NOSCRIPT: 1, SVG: 1, TEMPLATE: 1,
                IFRAME: 1, HEAD: 1, META: 1, LINK: 1, NAV: 1, ASIDE: 1,
                FOOTER: 1, FORM: 1, SELECT: 1, OPTION: 1, BUTTON: 1
            };
            var AD_PATTERN = /(^|[\s_-])(ad|ads|advert|advertisement|sponsor|sponsored|banner|cookie-banner|promo|share-buttons|social-share|sidebar)([\s_-]|$)/i;
            var COMMENT_SELECTORS = [
                '.timeline-comment .comment-body',
                '.js-comment-body',
                'shreddit-comment [slot="comment"]',
                '.commtext',
                '[data-testid="comment"]',
                '.comment-content',
                '.comment-body',
                '.comment',
                '.reply',
                '[itemprop="comment"]'
            ];
            var COMMENT_SELECTOR_UNION = COMMENT_SELECTORS.join(',');
            var CONTENT_SELECTOR = 'h1, h2, h3, h4, p, li, blockquote, pre';

            var isExcluded = function(el) {
                var cur = el;
                while (cur && cur.nodeType === 1) {
                    var tag = cur.tagName;
                    if (SKIP_TAGS[tag]) return true;
                    if (cur.getAttribute('aria-hidden') === 'true') return true;
                    var role = (cur.getAttribute('role') || '').toLowerCase();
                    if (role === 'navigation' || role === 'banner' || role === 'contentinfo' || role === 'complementary') {
                        return true;
                    }
                    if (cur.hasAttribute('data-ad') || cur.hasAttribute('data-ad-slot')) return true;
                    var idCls = (cur.id || '') + ' ' + (typeof cur.className === 'string' ? cur.className : '');
                    if (idCls.indexOf('google_ads') >= 0 || (cur !== el && AD_PATTERN.test(idCls))) {
                        return true;
                    }
                    if (tag === 'HEADER' && !cur.closest('article') && !cur.closest('main') && !cur.closest('.timeline-comment')) {
                        return true;
                    }
                    cur = cur.parentElement;
                }
                try {
                    var style = window.getComputedStyle(el);
                    if (!style || style.display === 'none' || style.visibility === 'hidden' || parseFloat(style.opacity) === 0) {
                        return true;
                    }
                } catch (_) {}
                var rect = el.getBoundingClientRect();
                return rect.width <= 0 || rect.height <= 0;
            };

            var normalizeText = function(el) {
                var raw = '';
                try {
                    raw = el.innerText || el.textContent || '';
                } catch (_) {
                    raw = el.textContent || '';
                }
                return String(raw).replace(/\s+/g, ' ').trim();
            };

            var hasDescendantMatch = function(el, selector) {
                try {
                    return el.querySelector(selector) !== null;
                } catch (_) {
                    return false;
                }
            };

            var isInsideCaptured = function(el, captured) {
                var cur = el.parentElement;
                while (cur) {
                    if (captured.has(cur)) return true;
                    cur = cur.parentElement;
                }
                return false;
            };

            var addCandidate = function(el, isComment, ctx) {
                if (!el || el.nodeType !== 1) return;
                if (ctx.captured.has(el) || isInsideCaptured(el, ctx.captured)) return;
                if (isExcluded(el)) return;
                var text = normalizeText(el);
                var tag = el.tagName;
                var minLen = (tag === 'H1' || tag === 'H2' || tag === 'H3' || tag === 'H4') ? 4 : 12;
                if (text.length < minLen || ctx.seenText.has(text)) return;
                if (text.length > 3000) {
                    text = text.slice(0, 3000);
                    ctx.truncated = true;
                }
                if (ctx.totalChars + text.length > ctx.maxChars) {
                    var remaining = ctx.maxChars - ctx.totalChars;
                    if (remaining >= 60 && ctx.blocks.length === 0) {
                        text = text.slice(0, remaining);
                        ctx.truncated = true;
                    } else {
                        ctx.truncated = true;
                        ctx.stopped = true;
                        return;
                    }
                }
                ctx.seq += 1;
                var id = 's' + ctx.seq;
                el.setAttribute('data-yuuka-sum-id', id);
                ctx.captured.add(el);
                ctx.seenText.add(text);
                ctx.totalChars += text.length;
                ctx.blocks.push({ id: id, text: text, isComment: Boolean(isComment) });
            };

            window.__yuukaSummary = {
                extractSnapshot: function(maxChars) {
                    var limit = Math.max(1000, parseInt(maxChars, 10) || 16000);
                    var oldNodes = document.querySelectorAll('[data-yuuka-sum-id]');
                    for (var i = 0; i < oldNodes.length; i++) {
                        oldNodes[i].removeAttribute('data-yuuka-sum-id');
                    }

                    var commentNodes = [];
                    try {
                        commentNodes = Array.prototype.slice.call(document.querySelectorAll(COMMENT_SELECTOR_UNION));
                    } catch (_) {}

                    var commentLeafCount = 0;
                    var commentNodeSet = new Set();
                    for (var c = 0; c < commentNodes.length; c++) {
                        var cEl = commentNodes[c];
                        if (hasDescendantMatch(cEl, COMMENT_SELECTOR_UNION)) continue;
                        commentNodeSet.add(cEl);
                        if (!isExcluded(cEl) && normalizeText(cEl).length >= 12) {
                            commentLeafCount += 1;
                        }
                    }

                    var root = document.querySelector('main, [role="main"]');
                    if (!root && commentLeafCount === 0) {
                        root = document.querySelector('article, [role="article"]');
                    }
                    if (!root) root = document.body;

                    var combined = [];
                    if (root) {
                        try {
                            combined = Array.prototype.slice.call(
                                root.querySelectorAll(CONTENT_SELECTOR + ',' + COMMENT_SELECTOR_UNION)
                            );
                        } catch (_) {}
                    }
                    if (combined.length === 0 && document.body && root !== document.body) {
                        try {
                            combined = Array.prototype.slice.call(
                                document.body.querySelectorAll(CONTENT_SELECTOR + ',' + COMMENT_SELECTOR_UNION)
                            );
                        } catch (_) {}
                    }
                    for (var k = 0; k < commentNodes.length; k++) {
                        var extraComment = commentNodes[k];
                        if (commentNodeSet.has(extraComment) && (!root || !root.contains(extraComment))) {
                            combined.push(extraComment);
                        }
                    }

                    var ctx = {
                        maxChars: limit,
                        totalChars: 0,
                        seq: 0,
                        blocks: [],
                        captured: new Set(),
                        seenText: new Set(),
                        truncated: false,
                        stopped: false
                    };

                    for (var j = 0; j < combined.length; j++) {
                        if (ctx.stopped) break;
                        var node = combined[j];
                        var isComment = commentNodeSet.has(node);
                        if (node.matches && node.matches(COMMENT_SELECTOR_UNION) && !isComment) continue;
                        if (node.tagName === 'LI' && node.querySelector('p, blockquote, pre')) continue;
                        addCandidate(node, isComment, ctx);
                    }

                    return JSON.stringify({
                        url: String(location.href || ''),
                        title: String(document.title || ''),
                        commentCount: commentLeafCount,
                        blocks: ctx.blocks,
                        truncated: ctx.truncated
                    });
                },

                highlightAnchor: function(anchorId) {
                    var id = String(anchorId || '').trim().toLowerCase();
                    if (!/^s\d+$/.test(id)) return false;
                    var el = document.querySelector('[data-yuuka-sum-id="' + id + '"]');
                    if (!el) return false;
                    clearHighlight();
                    try {
                        el.scrollIntoView({ behavior: 'smooth', block: 'center', inline: 'nearest' });
                    } catch (_) {
                        el.scrollIntoView(true);
                    }
                    var box = document.createElement('div');
                    box.id = OVERLAY_ID;
                    box.style.position = 'fixed';
                    box.style.pointerEvents = 'none';
                    box.style.zIndex = '2147483647';
                    box.style.border = '2px solid #2563EB';
                    box.style.background = 'rgba(37, 99, 235, 0.14)';
                    box.style.borderRadius = '8px';
                    box.style.boxSizing = 'border-box';
                    box.style.opacity = '1';
                    box.style.transition = 'opacity 320ms ease-out';
                    document.documentElement.appendChild(box);

                    var updateRect = function() {
                        var r = el.getBoundingClientRect();
                        var pad = 4;
                        var top = Math.max(0, r.top - pad);
                        var left = Math.max(0, r.left - pad);
                        var right = Math.min(window.innerWidth, r.right + pad);
                        var bottom = Math.min(window.innerHeight, r.bottom + pad);
                        box.style.top = top + 'px';
                        box.style.left = left + 'px';
                        box.style.width = Math.max(0, right - left) + 'px';
                        box.style.height = Math.max(0, bottom - top) + 'px';
                    };
                    updateRect();

                    var start = Date.now();
                    var tick = function() {
                        updateRect();
                        if (Date.now() - start < 750) {
                            state.raf = requestAnimationFrame(tick);
                        } else {
                            state.raf = null;
                        }
                    };
                    state.raf = requestAnimationFrame(tick);

                    state.fadeTimer = setTimeout(function() {
                        box.style.opacity = '0';
                        state.fadeTimer = null;
                    }, 1480);
                    state.timer = setTimeout(clearHighlight, 1820);
                    return true;
                }
            };
        })();
    """.trimIndent()

    fun buildExtractScript(maxChars: Int = DEFAULT_MAX_CHARS): String {
        val safeMax = maxChars.coerceIn(1_000, 64_000)
        return "(function(){if(!window.__yuukaSummary){$RUNTIME_JS}return window.__yuukaSummary.extractSnapshot($safeMax);})();"
    }

    fun buildHighlightScript(anchorId: String): String {
        val normalized = anchorId.trim().lowercase()
        val quoted = JSONObject.quote(normalized)
        return "(function(){if(!window.__yuukaSummary){$RUNTIME_JS}return window.__yuukaSummary.highlightAnchor($quoted);})();"
    }

    fun isValidAnchorId(anchorId: String): Boolean = ANCHOR_ID_REGEX.matches(anchorId.trim())

    fun parseSnapshotJson(rawEvalResult: String?): PageSummarySnapshot? {
        val decoded = decodeJsString(rawEvalResult) ?: return null
        val root = runCatching { JSONObject(decoded) }.getOrNull() ?: return null
        val url = root.optString("url", "")
        val title = root.optString("title", "")
        val commentCount = root.optInt("commentCount", 0)
        val truncated = root.optBoolean("truncated", false)
        val blocksArr = root.optJSONArray("blocks")
        val blocks = buildList {
            if (blocksArr != null) {
                for (i in 0 until blocksArr.length()) {
                    val obj = blocksArr.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").trim().lowercase()
                    val text = obj.optString("text", "").trim()
                    if (id.isEmpty() || text.isEmpty()) continue
                    add(SummaryBlock(anchorId = id, text = text, isComment = obj.optBoolean("isComment", false)))
                }
            }
        }
        val sampleText = buildString {
            for (block in blocks) {
                if (length >= 1_200) break
                if (isNotEmpty()) append(' ')
                append(block.text)
            }
        }.take(1_200)
        val detectedKind = SummaryClassifier.classify(
            url = url,
            title = title,
            commentBlockCount = maxOf(commentCount, blocks.count { it.isComment }),
            sampleText = sampleText,
        )
        return PageSummarySnapshot(
            url = url,
            title = title,
            detectedKind = detectedKind,
            blocks = blocks,
            truncated = truncated,
        )
    }

    fun parseBooleanResult(rawEvalResult: String?): Boolean {
        val decoded = decodeJsString(rawEvalResult)?.trim() ?: return false
        return decoded.equals("true", ignoreCase = true)
    }

    // WebView.evaluateJavascript wraps JS string return values in JSON string literals.
    private fun decodeJsString(raw: String?): String? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return runCatching {
            when (val token = JSONTokener(raw).nextValue()) {
                is String -> token
                else -> raw
            }
        }.getOrDefault(raw)
    }
}
