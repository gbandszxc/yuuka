package com.github.gbandszxc.yuuka.ai.userscript

import org.json.JSONObject

object UserscriptPreviewJs {
    const val RUNTIME_INIT_JS: String = """
        (function() {
            if (window.__yuukaUserscriptPreview) return;

            var MAX_MUTATIONS = 2000;
            var origAddEvent = EventTarget.prototype.addEventListener;
            var origRemoveEvent = EventTarget.prototype.removeEventListener;
            var origConsoleError = console.error;
            var OrigMutationObserver = window.MutationObserver;
            var origSetTimeout = window.setTimeout;
            var origSetInterval = window.setInterval;
            var origClearTimeout = window.clearTimeout;
            var origClearInterval = window.clearInterval;
            var origRaf = window.requestAnimationFrame;
            var origCancelRaf = window.cancelAnimationFrame;

            var state = {
                active: false,
                recorder: null,
                mutations: [],
                observers: [],
                timeouts: [],
                intervals: [],
                rafs: [],
                listeners: [],
                nodes: [],
                captureDepth: 0,
                hookInstalled: false,
                hookToken: 0,
                consoleErrors: null,
                values: Object.create(null),
                valueListeners: Object.create(null),
                menuCommands: Object.create(null),
                nextListenerId: 1,
                nextCmdId: 1
            };

            var formatShort = function(val) {
                if (val === undefined) return null;
                if (val === null) return null;
                if (typeof val === 'string') return val.length > 2000 ? val.slice(0, 2000) + '…' : val;
                if (typeof val === 'number' || typeof val === 'boolean') return val;
                if (val instanceof Error) return val.name + ': ' + val.message;
                try {
                    var seen = new WeakSet();
                    var s = JSON.stringify(val, function(k, v) {
                        if (typeof Element !== 'undefined' && v instanceof Element) {
                            return '<' + v.tagName.toLowerCase() + (v.id ? '#' + v.id : '') + '>';
                        }
                        if (typeof v === 'object' && v !== null) {
                            if (seen.has(v)) return '[Circular]';
                            seen.add(v);
                        }
                        return v;
                    });
                    if (!s) return String(val);
                    return s.length > 2000 ? s.slice(0, 2000) + '…' : s;
                } catch (_) {
                    try { return String(val); } catch (__) { return '[Unserializable]'; }
                }
            };

            var safeErrorMessage = function(err) {
                if (err === undefined || err === null) return 'Unknown error';
                if (err instanceof Error) return (err.name || 'Error') + ': ' + (err.message || '');
                try { return String(err); } catch (_) { return 'Unknown error'; }
            };

            var installListenerHook = function() {
                if (state.hookInstalled) return;
                state.hookInstalled = true;
                EventTarget.prototype.addEventListener = function(type, listener, options) {
                    if (state.captureDepth > 0 && listener) {
                        state.listeners.push({
                            target: this,
                            type: type,
                            listener: listener,
                            options: options
                        });
                    }
                    return origAddEvent.call(this, type, listener, options);
                };
            };

            var uninstallListenerHook = function() {
                if (!state.hookInstalled) return;
                state.hookInstalled = false;
                EventTarget.prototype.addEventListener = origAddEvent;
            };

            var wrapCallback = function(fn) {
                if (typeof fn !== 'function') return fn;
                return function() {
                    var wasCapturing = state.active;
                    if (wasCapturing) {
                        installListenerHook();
                        state.captureDepth += 1;
                    }
                    try {
                        return fn.apply(this, arguments);
                    } finally {
                        if (wasCapturing) {
                            state.captureDepth = Math.max(0, state.captureDepth - 1);
                            if (state.captureDepth === 0) uninstallListenerHook();
                        }
                    }
                };
            };

            var startRecorder = function() {
                if (!OrigMutationObserver || !document.documentElement) return;
                state.mutations = [];
                var rec = new OrigMutationObserver(function(records) {
                    if (state.mutations.length >= MAX_MUTATIONS) return;
                    for (var i = 0; i < records.length; i++) {
                        if (state.mutations.length >= MAX_MUTATIONS) break;
                        state.mutations.push(records[i]);
                    }
                });
                rec.observe(document.documentElement, {
                    subtree: true,
                    childList: true,
                    attributes: true,
                    attributeOldValue: true,
                    characterData: true,
                    characterDataOldValue: true
                });
                state.recorder = rec;
            };

            var flushRecorder = function() {
                if (!state.recorder) return;
                try {
                    var pending = state.recorder.takeRecords();
                    for (var i = 0; i < pending.length && state.mutations.length < MAX_MUTATIONS; i++) {
                        state.mutations.push(pending[i]);
                    }
                } catch (_) {}
            };

            var replayMutationsReverse = function(records) {
                var undone = 0;
                for (var i = records.length - 1; i >= 0; i--) {
                    var m = records[i];
                    try {
                        if (m.type === 'attributes') {
                            if (m.oldValue === null) {
                                m.target.removeAttribute(m.attributeName);
                            } else {
                                m.target.setAttribute(m.attributeName, m.oldValue);
                            }
                            undone += 1;
                        } else if (m.type === 'characterData') {
                            if (m.oldValue !== null) {
                                m.target.nodeValue = m.oldValue;
                                undone += 1;
                            }
                        } else if (m.type === 'childList') {
                            for (var a = 0; a < m.addedNodes.length; a++) {
                                var added = m.addedNodes[a];
                                if (added && added.parentNode === m.target) {
                                    m.target.removeChild(added);
                                    undone += 1;
                                }
                            }
                            for (var r = m.removedNodes.length - 1; r >= 0; r--) {
                                var removed = m.removedNodes[r];
                                if (!removed) continue;
                                var ref = m.nextSibling && m.nextSibling.parentNode === m.target ? m.nextSibling : null;
                                m.target.insertBefore(removed, ref);
                                undone += 1;
                            }
                        }
                    } catch (_) {}
                }
                return undone;
            };

            var revert = function() {
                flushRecorder();
                if (state.recorder) {
                    try { state.recorder.disconnect(); } catch (_) {}
                    state.recorder = null;
                }
                state.active = false;
                state.captureDepth = 0;
                uninstallListenerHook();

                var obsCount = state.observers.length;
                for (var i = 0; i < obsCount; i++) {
                    try { state.observers[i].disconnect(); } catch (_) {}
                }
                state.observers = [];

                var timerCount = state.timeouts.length + state.intervals.length + state.rafs.length;
                for (var t = 0; t < state.timeouts.length; t++) {
                    try { origClearTimeout.call(window, state.timeouts[t]); } catch (_) {}
                }
                for (var iv = 0; iv < state.intervals.length; iv++) {
                    try { origClearInterval.call(window, state.intervals[iv]); } catch (_) {}
                }
                for (var rf = 0; rf < state.rafs.length; rf++) {
                    try { origCancelRaf.call(window, state.rafs[rf]); } catch (_) {}
                }
                state.timeouts = [];
                state.intervals = [];
                state.rafs = [];

                var listenerCount = state.listeners.length;
                for (var l = 0; l < listenerCount; l++) {
                    var entry = state.listeners[l];
                    try { origRemoveEvent.call(entry.target, entry.type, entry.listener, entry.options); } catch (_) {}
                }
                state.listeners = [];

                var nodeCount = 0;
                for (var n = state.nodes.length - 1; n >= 0; n--) {
                    var node = state.nodes[n];
                    try {
                        if (node && node.parentNode) {
                            node.parentNode.removeChild(node);
                            nodeCount += 1;
                        }
                    } catch (_) {}
                }
                state.nodes = [];

                var undone = replayMutationsReverse(state.mutations);
                state.mutations = [];
                state.menuCommands = Object.create(null);

                return JSON.stringify({
                    reverted: true,
                    undoneMutations: undone,
                    disconnectedObservers: obsCount,
                    clearedTimers: timerCount,
                    removedListeners: listenerCount,
                    removedStyles: nodeCount
                });
            };

            var createSandbox = function(meta) {
                state.values = Object.create(null);
                state.valueListeners = Object.create(null);
                state.menuCommands = Object.create(null);
                var trackedNodeCount = function() { return state.nodes.length; };
                var gmAddStyle = function(css) {
                    var style = document.createElement('style');
                    style.setAttribute('data-yuuka-preview', '1');
                    style.textContent = String(css || '');
                    (document.head || document.documentElement || document.body).appendChild(style);
                    state.nodes.push(style);
                    return style;
                };
                var gmAddElement = function(parentOrTag, tagOrAttrs, maybeAttrs) {
                    var parent = document.head || document.documentElement || document.body;
                    var tag = parentOrTag;
                    var attrs = tagOrAttrs;
                    if (parentOrTag && typeof parentOrTag === 'object' && parentOrTag.appendChild) {
                        parent = parentOrTag;
                        tag = tagOrAttrs;
                        attrs = maybeAttrs;
                    }
                    var el = document.createElement(String(tag));
                    el.setAttribute('data-yuuka-preview', '1');
                    if (attrs && typeof attrs === 'object') {
                        var keys = Object.keys(attrs);
                        for (var i = 0; i < keys.length; i++) {
                            var k = keys[i];
                            if (k === 'textContent') el.textContent = String(attrs[k]);
                            else el.setAttribute(k, String(attrs[k]));
                        }
                    }
                    parent.appendChild(el);
                    state.nodes.push(el);
                    return el;
                };
                var gmGetValue = function(key, defVal) {
                    return Object.prototype.hasOwnProperty.call(state.values, key) ? state.values[key] : defVal;
                };
                var gmSetValue = function(key, val) {
                    var oldVal = state.values[key];
                    state.values[key] = val;
                    var listeners = state.valueListeners;
                    Object.keys(listeners).forEach(function(id) {
                        var rec = listeners[id];
                        if (rec && rec.key === key) {
                            try { rec.cb(key, oldVal, val, false); } catch (_) {}
                        }
                    });
                };
                var gmDeleteValue = function(key) {
                    delete state.values[key];
                };
                var gmListValues = function() {
                    return Object.keys(state.values);
                };
                var gmAddValueChangeListener = function(key, cb) {
                    var id = state.nextListenerId++;
                    state.valueListeners[id] = { key: key, cb: cb };
                    return id;
                };
                var gmRemoveValueChangeListener = function(id) {
                    delete state.valueListeners[id];
                };
                var gmRegisterMenu = function(caption, cb) {
                    var id = 'preview_cmd_' + (state.nextCmdId++);
                    state.menuCommands[id] = { caption: caption, cb: cb };
                    return id;
                };
                var gmUnregisterMenu = function(id) {
                    delete state.menuCommands[id];
                };
                var gmXhr = function(details) {
                    details = details || {};
                    var url = String(details.url || '');
                    var method = String(details.method || 'GET').toUpperCase();
                    var onerror = typeof details.onerror === 'function' ? details.onerror : null;
                    var onload = typeof details.onload === 'function' ? details.onload : null;
                    var sameOrigin = false;
                    try {
                        sameOrigin = new URL(url, location.href).origin === location.origin;
                    } catch (_) {}
                    if (!sameOrigin) {
                        var crossErr = { status: 0, statusText: 'Cross-origin GM_xmlhttpRequest unavailable in preview', error: 'cross_origin_preview' };
                        if (onerror) origSetTimeout.call(window, function() { onerror(crossErr); }, 0);
                        return { abort: function() {} };
                    }
                    var ctrl = typeof AbortController === 'function' ? new AbortController() : null;
                    fetch(url, {
                        method: method,
                        headers: details.headers || undefined,
                        body: method !== 'GET' && method !== 'HEAD' ? details.data : undefined,
                        signal: ctrl ? ctrl.signal : undefined
                    }).then(function(resp) {
                        return resp.text().then(function(text) {
                            if (onload) {
                                onload({
                                    status: resp.status,
                                    statusText: resp.statusText,
                                    responseText: text,
                                    response: text,
                                    finalUrl: resp.url || url
                                });
                            }
                        });
                    }).catch(function(err) {
                        if (onerror) onerror({ status: 0, statusText: safeErrorMessage(err), error: safeErrorMessage(err) });
                    });
                    return { abort: function() { if (ctrl) ctrl.abort(); } };
                };
                var gmInfo = {
                    scriptHandler: 'YuukaPreview',
                    version: '1.0',
                    script: {
                        name: meta && meta.name ? meta.name : 'Preview Script',
                        namespace: meta && meta.namespace ? meta.namespace : 'yuuka.ai',
                        version: meta && meta.version ? meta.version : '1.0.0',
                        matches: meta && Array.isArray(meta.matches) ? meta.matches : [],
                        grant: meta && Array.isArray(meta.grants) ? meta.grants : []
                    }
                };
                var gmLog = function() {
                    if (window.console && typeof window.console.log === 'function') {
                        window.console.log.apply(window.console, arguments);
                    }
                };
                var gmAsync = {
                    info: gmInfo,
                    getValue: function(k, d) { return Promise.resolve(gmGetValue(k, d)); },
                    setValue: function(k, v) { gmSetValue(k, v); return Promise.resolve(); },
                    deleteValue: function(k) { gmDeleteValue(k); return Promise.resolve(); },
                    listValues: function() { return Promise.resolve(gmListValues()); },
                    addStyle: function(css) { return Promise.resolve(gmAddStyle(css)); },
                    addElement: function(a, b, c) { return Promise.resolve(gmAddElement(a, b, c)); },
                    registerMenuCommand: function(cap, cb) { return Promise.resolve(gmRegisterMenu(cap, cb)); },
                    unregisterMenuCommand: function(id) { gmUnregisterMenu(id); return Promise.resolve(); },
                    setClipboard: function() { return Promise.resolve(); },
                    notification: function() { return Promise.resolve(); },
                    openInTab: function() { return { close: function() {} }; },
                    xmlHttpRequest: gmXhr,
                    getResourceText: function() { return Promise.resolve(''); },
                    getResourceUrl: function() { return Promise.resolve(''); }
                };
                var TrackedObserver = function(cb) {
                    var obs = new OrigMutationObserver(wrapCallback(cb));
                    state.observers.push(obs);
                    return obs;
                };
                TrackedObserver.prototype = OrigMutationObserver ? OrigMutationObserver.prototype : {};
                var trackedSetTimeout = function(fn, delay) {
                    var args = Array.prototype.slice.call(arguments, 2);
                    var wrapped = typeof fn === 'function' ? wrapCallback(fn) : fn;
                    var id = origSetTimeout.apply(window, [wrapped, delay].concat(args));
                    state.timeouts.push(id);
                    return id;
                };
                var trackedSetInterval = function(fn, delay) {
                    var args = Array.prototype.slice.call(arguments, 2);
                    var wrapped = typeof fn === 'function' ? wrapCallback(fn) : fn;
                    var id = origSetInterval.apply(window, [wrapped, delay].concat(args));
                    state.intervals.push(id);
                    return id;
                };
                var trackedRaf = function(fn) {
                    var id = origRaf.call(window, wrapCallback(fn));
                    state.rafs.push(id);
                    return id;
                };
                return {
                    args: [
                        gmInfo,
                        gmGetValue,
                        gmSetValue,
                        gmDeleteValue,
                        gmListValues,
                        gmAddValueChangeListener,
                        gmRemoveValueChangeListener,
                        gmXhr,
                        function() { return { abort: function() {} }; },
                        gmAddStyle,
                        gmAddElement,
                        function() { return ''; },
                        function() { return ''; },
                        gmRegisterMenu,
                        gmUnregisterMenu,
                        function() { return { close: function() {} }; },
                        function() {},
                        function() {},
                        gmLog,
                        gmAsync,
                        window,
                        window,
                        TrackedObserver,
                        trackedSetTimeout,
                        trackedSetInterval,
                        trackedRaf,
                        origClearTimeout.bind(window),
                        origClearInterval.bind(window),
                        origCancelRaf.bind(window)
                    ],
                    addedStyles: trackedNodeCount
                };
            };

            var waitMs = function(ms) {
                return new Promise(function(resolve) { origSetTimeout.call(window, resolve, ms); });
            };

            window.__yuukaUserscriptPreview = {
                _pendingFn: null,
                _verifyFn: null,
                revert: revert,
                runPending: function(token, metaJson, timeoutMs) {
                    var ms = Math.max(200, Math.min(20000, parseInt(timeoutMs, 10) || 8000));
                    var fn = window.__yuukaUserscriptPreview._pendingFn;
                    var verifyFn = window.__yuukaUserscriptPreview._verifyFn;
                    window.__yuukaUserscriptPreview._pendingFn = null;
                    window.__yuukaUserscriptPreview._verifyFn = null;

                    var reportDone = false;
                    var startedAt = Date.now();
                    var capturedErrors = [];
                    var timer = null;
                    var restoreConsole = function() {
                        console.error = origConsoleError;
                    };
                    var finish = function(payload) {
                        if (reportDone) return;
                        reportDone = true;
                        if (timer) {
                            origClearTimeout.call(window, timer);
                            timer = null;
                        }
                        restoreConsole();
                        uninstallListenerHook();
                        state.captureDepth = 0;
                        try {
                            if (window.__YuukaPluginBridge && window.__YuukaPluginBridge.onAiEvalResult) {
                                window.__YuukaPluginBridge.onAiEvalResult(String(token), JSON.stringify(payload));
                            }
                        } catch (_) {}
                    };

                    if (typeof fn !== 'function') {
                        finish({
                            ok: false,
                            runtimeMs: 0,
                            domMutations: 0,
                            addedStyles: 0,
                            observers: 0,
                            listeners: 0,
                            timers: 0,
                            consoleErrors: [],
                            verifyResult: null,
                            error: 'Userscript function was not registered (syntax error)'
                        });
                        return 'error';
                    }

                    revert();
                    var meta = {};
                    try { meta = JSON.parse(metaJson || '{}'); } catch (_) {}

                    state.active = true;
                    state.consoleErrors = capturedErrors;
                    console.error = function() {
                        var parts = [];
                        for (var i = 0; i < arguments.length; i++) {
                            parts.push(safeErrorMessage(arguments[i]));
                        }
                        if (capturedErrors.length < 20) capturedErrors.push(parts.join(' ').slice(0, 400));
                        return origConsoleError.apply(console, arguments);
                    };

                    timer = origSetTimeout.call(window, function() {
                        flushRecorder();
                        finish({
                            ok: false,
                            runtimeMs: Date.now() - startedAt,
                            domMutations: state.mutations.length,
                            addedStyles: state.nodes.length,
                            observers: state.observers.length,
                            listeners: state.listeners.length,
                            timers: state.timeouts.length + state.intervals.length + state.rafs.length,
                            consoleErrors: capturedErrors.slice(0, 10),
                            verifyResult: null,
                            error: 'Preview timed out after ' + ms + 'ms'
                        });
                    }, ms);

                    var sandbox = createSandbox(meta);
                    startRecorder();
                    installListenerHook();
                    state.captureDepth = 1;

                    var runError = null;
                    var promise;
                    try {
                        promise = Promise.resolve(fn.apply(window, sandbox.args));
                    } catch (err) {
                        runError = safeErrorMessage(err);
                        promise = Promise.resolve();
                    } finally {
                        state.captureDepth = 0;
                        uninstallListenerHook();
                    }

                    promise.then(function() {
                        return waitMs(150);
                    }, function(rej) {
                        runError = runError || safeErrorMessage(rej);
                        return waitMs(50);
                    }).then(function() {
                        flushRecorder();
                        var verifyValue = null;
                        if (typeof verifyFn === 'function' && !runError) {
                            try {
                                var q1 = function(s) { return document.querySelector(s); };
                                var qAll = function(s) { return Array.prototype.slice.call(document.querySelectorAll(s)); };
                                return Promise.resolve(verifyFn(window.$0 || null, q1, qAll)).then(function(res) {
                                    verifyValue = formatShort(res);
                                    finish({
                                        ok: true,
                                        runtimeMs: Date.now() - startedAt,
                                        domMutations: state.mutations.length,
                                        addedStyles: sandbox.addedStyles(),
                                        observers: state.observers.length,
                                        listeners: state.listeners.length,
                                        timers: state.timeouts.length + state.intervals.length + state.rafs.length,
                                        consoleErrors: capturedErrors.slice(0, 10),
                                        verifyResult: verifyValue,
                                        error: null
                                    });
                                }, function(vErr) {
                                    finish({
                                        ok: false,
                                        runtimeMs: Date.now() - startedAt,
                                        domMutations: state.mutations.length,
                                        addedStyles: sandbox.addedStyles(),
                                        observers: state.observers.length,
                                        listeners: state.listeners.length,
                                        timers: state.timeouts.length + state.intervals.length + state.rafs.length,
                                        consoleErrors: capturedErrors.slice(0, 10),
                                        verifyResult: null,
                                        error: 'Verification error: ' + safeErrorMessage(vErr)
                                    });
                                });
                            } catch (vErr) {
                                finish({
                                    ok: false,
                                    runtimeMs: Date.now() - startedAt,
                                    domMutations: state.mutations.length,
                                    addedStyles: sandbox.addedStyles(),
                                    observers: state.observers.length,
                                    listeners: state.listeners.length,
                                    timers: state.timeouts.length + state.intervals.length + state.rafs.length,
                                    consoleErrors: capturedErrors.slice(0, 10),
                                    verifyResult: null,
                                    error: 'Verification error: ' + safeErrorMessage(vErr)
                                });
                                return;
                            }
                        }
                        finish({
                            ok: runError === null,
                            runtimeMs: Date.now() - startedAt,
                            domMutations: state.mutations.length,
                            addedStyles: sandbox.addedStyles(),
                            observers: state.observers.length,
                            listeners: state.listeners.length,
                            timers: state.timeouts.length + state.intervals.length + state.rafs.length,
                            consoleErrors: capturedErrors.slice(0, 10),
                            verifyResult: verifyValue,
                            error: runError
                        });
                    });
                    return 'scheduled';
                }
            };
        })();
    """

    // Direct function literal registration compiles via WebView.evaluateJavascript without violating page CSP unsafe-eval.
    fun buildRegisterScriptFnJs(bodyCode: String): String = buildString(bodyCode.length + 512) {
        append("(function(){\n")
        append("var p = window.__yuukaUserscriptPreview;\n")
        append("if (!p) return 'no_runtime';\n")
        append("p._pendingFn = async function(")
        append("GM_info, GM_getValue, GM_setValue, GM_deleteValue, GM_listValues, ")
        append("GM_addValueChangeListener, GM_removeValueChangeListener, GM_xmlhttpRequest, GM_download, ")
        append("GM_addStyle, GM_addElement, GM_getResourceText, GM_getResourceURL, GM_registerMenuCommand, ")
        append("GM_unregisterMenuCommand, GM_openInTab, GM_setClipboard, GM_notification, GM_log, ")
        append("GM, unsafeWindow, window, MutationObserver, setTimeout, setInterval, requestAnimationFrame, ")
        append("clearTimeout, clearInterval, cancelAnimationFrame")
        append(") {\n")
        append(bodyCode)
        append("\n};\n")
        append("return 'registered';\n")
        append("})();")
    }

    fun buildRegisterVerifyFnJs(verifyJs: String, asExpression: Boolean): String = buildString(verifyJs.length + 180) {
        append("(function(){\n")
        append("var p = window.__yuukaUserscriptPreview;\n")
        append("if (!p) return 'no_runtime';\n")
        append("p._verifyFn = async function($0, $, $$) {\n")
        if (asExpression) {
            append("return (\n")
            append(verifyJs)
            append("\n);\n")
        } else {
            append(verifyJs)
            append("\n")
        }
        append("};\n")
        append("return 'registered';\n")
        append("})();")
    }

    fun buildRunPendingJs(token: String, metaJson: String, timeoutMs: Long): String {
        val safeTimeout = timeoutMs.coerceIn(200L, 20_000L)
        return "window.__yuukaUserscriptPreview ? window.__yuukaUserscriptPreview.runPending(" +
            "${JSONObject.quote(token)}, ${JSONObject.quote(metaJson)}, $safeTimeout) : 'no_runtime'"
    }

    const val REVERT_JS: String =
        "window.__yuukaUserscriptPreview ? window.__yuukaUserscriptPreview.revert() : JSON.stringify({reverted:false})"
}
