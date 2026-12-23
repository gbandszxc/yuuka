package com.github.gbandszxc.yuuka.ai.autofill

import org.json.JSONObject

object SmartAutofillJs {
    const val RUNTIME_JS: String = """
        (function() {
            if (window.__yuukaAutofill) return;

            var MAX_FIELDS = 60;
            var MAX_OPTIONS = 40;
            var FORBIDDEN_TYPES = {
                password: 1,
                hidden: 1,
                file: 1,
                submit: 1,
                button: 1,
                image: 1,
                reset: 1
            };
            var FORBIDDEN_AUTOCOMPLETE = {
                'one-time-code': 1,
                'cc-csc': 1,
                'cc-number': 1,
                'cc-exp': 1,
                'cc-exp-month': 1,
                'cc-exp-year': 1,
                'current-password': 1,
                'new-password': 1
            };
            var OTP_RE = /otp|captcha|verification.?code|verify.?code|one.?time|auth.?code|totp|2fa|验证码|校验码|动态码/i;
            var CARD_RE = /cvv|cvc|cc-csc|cc-number|card.?number|security.?code|card.?code|cc-exp|expir(?:y|ation)|卡号|安全码|有效期/i;

            var cleanText = function(val, limit) {
                if (val === undefined || val === null) return '';
                var s = String(val).replace(/\s+/g, ' ').trim();
                return s.length > limit ? s.slice(0, limit) : s;
            };

            var isVisible = function(el) {
                try {
                    var rect = el.getBoundingClientRect();
                    if (rect.width <= 0 || rect.height <= 0) return false;
                    var cs = window.getComputedStyle(el);
                    if (!cs) return true;
                    return cs.display !== 'none' && cs.visibility !== 'hidden' && parseFloat(cs.opacity) !== 0;
                } catch (_) {
                    return false;
                }
            };

            var isEditableTarget = function(el) {
                if (!el || el.nodeType !== 1) return false;
                if (el.disabled || el.readOnly) return false;
                var ariaDisabled = el.getAttribute('aria-disabled');
                if (ariaDisabled === 'true') return false;
                return isVisible(el);
            };

            var readLabel = function(el) {
                var labelledBy = el.getAttribute('aria-labelledby');
                if (labelledBy) {
                    var parts = [];
                    var ids = labelledBy.trim().split(/\s+/);
                    for (var i = 0; i < ids.length; i++) {
                        var ref = document.getElementById(ids[i]);
                        if (ref) {
                            var txt = cleanText(ref.textContent, 120);
                            if (txt) parts.push(txt);
                        }
                    }
                    if (parts.length > 0) return cleanText(parts.join(' '), 160);
                }
                var ariaLabel = cleanText(el.getAttribute('aria-label'), 160);
                if (ariaLabel) return ariaLabel;
                if (el.labels && el.labels.length > 0) {
                    var lblText = cleanText(el.labels[0].textContent, 160);
                    if (lblText) return lblText;
                }
                if (el.id) {
                    var escaped = (window.CSS && CSS.escape) ? CSS.escape(el.id) : el.id.replace(/([^\w-])/g, '\\' + '\x241');
                    var forLabel = document.querySelector('label[for="' + escaped + '"]');
                    if (forLabel) {
                        var flText = cleanText(forLabel.textContent, 160);
                        if (flText) return flText;
                    }
                }
                var parentLabel = el.closest ? el.closest('label') : null;
                if (parentLabel) {
                    var plText = cleanText(parentLabel.textContent, 160);
                    if (plText) return plText;
                }
                return '';
            };

            var readSectionHeading = function(el) {
                var fieldset = el.closest ? el.closest('fieldset') : null;
                if (fieldset) {
                    var legend = fieldset.querySelector('legend');
                    if (legend) {
                        var legendText = cleanText(legend.textContent, 120);
                        if (legendText) return legendText;
                    }
                }
                var cur = el;
                for (var depth = 0; depth < 5 && cur && cur !== document.body; depth++) {
                    var prev = cur.previousElementSibling;
                    var steps = 0;
                    while (prev && steps < 4) {
                        var pTag = (prev.tagName || '').toLowerCase();
                        if (pTag === 'h1' || pTag === 'h2' || pTag === 'h3' || pTag === 'h4' || pTag === 'legend') {
                            var hText = cleanText(prev.textContent, 120);
                            if (hText) return hText;
                        }
                        var nested = prev.querySelector ? prev.querySelector('h1,h2,h3,h4,legend') : null;
                        if (nested) {
                            var nhText = cleanText(nested.textContent, 120);
                            if (nhText) return nhText;
                        }
                        prev = prev.previousElementSibling;
                        steps++;
                    }
                    cur = cur.parentElement;
                }
                return '';
            };

            var isForbidden = function(el, type, label) {
                var normType = String(type || '').toLowerCase().trim();
                if (FORBIDDEN_TYPES[normType]) return true;
                var ac = String(el.getAttribute('autocomplete') || '').toLowerCase().trim();
                if (ac) {
                    var tokens = ac.split(/\s+/);
                    for (var i = 0; i < tokens.length; i++) {
                        if (FORBIDDEN_AUTOCOMPLETE[tokens[i]]) return true;
                    }
                }
                var haystack = [
                    el.getAttribute('name') || '',
                    el.id || '',
                    ac,
                    el.getAttribute('placeholder') || '',
                    label || ''
                ].join(' ');
                return OTP_RE.test(haystack) || CARD_RE.test(haystack);
            };

            var setNativeValue = function(el, val) {
                var tag = (el.tagName || '').toLowerCase();
                var proto = null;
                if (tag === 'textarea') proto = window.HTMLTextAreaElement && HTMLTextAreaElement.prototype;
                else if (tag === 'select') proto = window.HTMLSelectElement && HTMLSelectElement.prototype;
                else if (tag === 'input') proto = window.HTMLInputElement && HTMLInputElement.prototype;
                var desc = proto ? Object.getOwnPropertyDescriptor(proto, 'value') : null;
                // Call the prototype setter directly so React/Vue controlled-input value trackers detect the mutation.
                if (desc && desc.set) {
                    desc.set.call(el, val);
                } else {
                    el.value = val;
                }
            };

            var setNativeChecked = function(el, checked) {
                var desc = window.HTMLInputElement && Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'checked');
                if (desc && desc.set) {
                    desc.set.call(el, Boolean(checked));
                } else {
                    el.checked = Boolean(checked);
                }
            };

            var dispatchFieldEvents = function(el) {
                el.dispatchEvent(new Event('focus', { bubbles: true }));
                el.dispatchEvent(new Event('input', { bubbles: true }));
                el.dispatchEvent(new Event('change', { bubbles: true }));
                el.dispatchEvent(new Event('blur', { bubbles: true }));
            };

            window.__yuukaAutofill = {
                scanForms: function() {
                    var stale = document.querySelectorAll('[data-yuuka-af-id]');
                    for (var s = 0; s < stale.length; s++) {
                        stale[s].removeAttribute('data-yuuka-af-id');
                    }
                    var nodes = document.querySelectorAll('input, textarea, select, [contenteditable="true"], [contenteditable=""]');
                    var fields = [];
                    var seq = 0;
                    for (var i = 0; i < nodes.length && fields.length < MAX_FIELDS; i++) {
                        var el = nodes[i];
                        if (!isEditableTarget(el)) continue;
                        var tag = (el.tagName || '').toLowerCase();
                        var isCE = tag !== 'input' && tag !== 'textarea' && tag !== 'select';
                        var type = isCE ? 'contenteditable' : String(el.getAttribute('type') || (tag === 'input' ? 'text' : tag)).toLowerCase();
                        var label = readLabel(el);
                        if (isForbidden(el, type, label)) continue;

                        seq++;
                        var afId = 'af' + seq;
                        el.setAttribute('data-yuuka-af-id', afId);

                        var currentVal = isCE ? (el.textContent || '') : (el.value || '');
                        var item = {
                            id: afId,
                            tag: tag,
                            type: type,
                            name: cleanText(el.getAttribute('name'), 100),
                            htmlId: cleanText(el.id, 100),
                            autocomplete: cleanText(el.getAttribute('autocomplete'), 100),
                            placeholder: cleanText(el.getAttribute('placeholder'), 140),
                            label: label,
                            sectionHeading: readSectionHeading(el),
                            currentValueLength: String(currentVal).length
                        };
                        if (tag === 'select' && el.options) {
                            var opts = [];
                            for (var o = 0; o < el.options.length && opts.length < MAX_OPTIONS; o++) {
                                var opt = el.options[o];
                                if (opt.disabled) continue;
                                opts.push({
                                    value: String(opt.value || ''),
                                    text: cleanText(opt.textContent, 100)
                                });
                            }
                            item.options = opts;
                        }
                        fields.push(item);
                    }
                    return JSON.stringify({
                        url: location.href || '',
                        fields: fields
                    });
                },

                applyValues: function(assignmentsJson) {
                    var list;
                    try {
                        list = typeof assignmentsJson === 'string' ? JSON.parse(assignmentsJson) : assignmentsJson;
                    } catch (_) {
                        return JSON.stringify({ applied: 0 });
                    }
                    if (!Array.isArray(list)) return JSON.stringify({ applied: 0 });

                    var byAfId = Object.create(null);
                    var tagged = document.querySelectorAll('[data-yuuka-af-id]');
                    for (var t = 0; t < tagged.length; t++) {
                        byAfId[tagged[t].getAttribute('data-yuuka-af-id')] = tagged[t];
                    }

                    var applied = 0;
                    for (var i = 0; i < list.length; i++) {
                        var entry = list[i];
                        if (!entry || !entry.id) continue;
                        var el = byAfId[String(entry.id)];
                        if (!el || !isEditableTarget(el)) continue;
                        var tag = (el.tagName || '').toLowerCase();
                        var isCE = tag !== 'input' && tag !== 'textarea' && tag !== 'select';
                        var type = isCE ? 'contenteditable' : String(el.getAttribute('type') || (tag === 'input' ? 'text' : tag)).toLowerCase();
                        if (isForbidden(el, type, readLabel(el))) continue;

                        var rawValue = entry.value === undefined || entry.value === null ? '' : String(entry.value);
                        try { el.focus(); } catch (_) {}
                        if (isCE) {
                            el.textContent = rawValue;
                        } else if (tag === 'input' && (type === 'checkbox' || type === 'radio')) {
                            var normalized = rawValue.trim().toLowerCase();
                            setNativeChecked(el, normalized === 'true' || normalized === '1' || normalized === 'on' || normalized === 'yes');
                        } else {
                            setNativeValue(el, rawValue);
                        }
                        dispatchFieldEvents(el);
                        applied++;
                    }
                    return JSON.stringify({ applied: applied });
                }
            };
        })();
    """

    fun scanScript(): String = "(function(){$RUNTIME_JS;return window.__yuukaAutofill.scanForms();})();"

    fun applyScript(assignmentsJson: String): String =
        "(function(){$RUNTIME_JS;return window.__yuukaAutofill.applyValues(${JSONObject.quote(assignmentsJson)});})();"
}
