package com.github.gbandszxc.yuuka.ai.translate

import org.json.JSONArray
import org.json.JSONObject

object PageTranslateJs {
    private val RUNTIME_JS = """
(() => {
  if (window.__yuukaTranslate && window.__yuukaTranslate.version === 1) {
    return "ok";
  }

  const BLOCK_SELECTOR = "p,h1,h2,h3,h4,h5,h6,li,blockquote,td,th,figcaption,dt,dd,summary";
  const LEAF_SELECTOR = "div,article,section";
  const SKIP_TAGS = new Set([
    "SCRIPT", "STYLE", "NOSCRIPT", "CODE", "PRE", "KBD", "SAMP",
    "SVG", "MATH", "INPUT", "TEXTAREA", "SELECT", "BUTTON",
    "NAV", "FOOTER", "CANVAS", "IFRAME", "VIDEO", "AUDIO"
  ]);
  const INLINE_TAGS = new Set([
    "A", "CODE", "STRONG", "B", "EM", "I", "MARK", "SPAN",
    "ABBR", "CITE", "Q", "SUB", "SUP", "SMALL"
  ]);
  const SAFE_ATTRS = new Set(["class", "style", "title", "target", "rel"]);
  const URL_ONLY_RE = /^(?:https?:\/\/|www\.)\S+$/i;
  const LETTER_RE = /[\p{L}]/u;
  const TAG_SPLIT_RE = /<(\/?)t(\d+)>/g;
  const STYLE_ID = "yuuka-translate-style";
  const MAX_INLINE_TAGS = 16;

  const state = {
    version: 1,
    nextId: 1,
    displayMode: "bilingual",
    stylePreset: "bar",
    blocks: new Map(),
    order: [],
    pending: new Set(),
    inflight: new Set(),
    translated: new Set(),
    skipped: new Set(),
    visibleIds: new Set(),
    perBlockOverride: new Map(),
    observer: null,
    lastEditable: null,
    listenersInstalled: false,
    touchTimer: null,
    touchStart: null,
  };

  function hashText(str) {
    let h = 2166136261;
    for (let i = 0; i < str.length; i++) {
      h ^= str.charCodeAt(i);
      h = Math.imul(h, 16777619);
    }
    return (h >>> 0).toString(16).padStart(8, "0");
  }

  function isSafeHref(raw) {
    const val = (raw || "").trim();
    if (!val) return false;
    if (val.startsWith("#") || val.startsWith("/") || val.startsWith("./") || val.startsWith("../")) {
      return true;
    }
    const lower = val.toLowerCase();
    return lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("mailto:");
  }

  function ensureStyle() {
    let style = document.getElementById(STYLE_ID);
    if (style) return style;
    style = document.createElement("style");
    style.id = STYLE_ID;
    style.textContent = [
      ".yuuka-tr-orig{display:contents;}",
      ".yuuka-tr-orig.yuuka-tr-hide{display:none!important;}",
      ".yuuka-tr-inline{display:block;margin-top:0.24em;margin-bottom:0.12em;white-space:pre-wrap;word-break:break-word;font-family:inherit;line-height:1.58;border-radius:4px;box-sizing:border-box;}",
      ".yuuka-tr-inline.yuuka-tr-hide{display:none!important;}",
      ".yuuka-tr-inline.yuuka-tr-only{margin-top:0;margin-bottom:0;line-height:inherit;font-size:inherit;font-weight:inherit;}",
      ".yuuka-tr-inline.yuuka-tr-bar{border-left:2.5px solid var(--yuuka-tr-bar,rgba(37,99,235,0.58));padding-left:0.55em;color:var(--yuuka-tr-fg,inherit);}",
      ".yuuka-tr-inline.yuuka-tr-tint{background:var(--yuuka-tr-bg,rgba(37,99,235,0.065));padding:0.2em 0.45em;color:var(--yuuka-tr-fg,inherit);}",
      ".yuuka-tr-inline.yuuka-tr-underline{text-decoration:underline;text-decoration-style:dashed;text-decoration-color:var(--yuuka-tr-ul,rgba(37,99,235,0.38));text-underline-offset:0.24em;text-decoration-thickness:1.5px;color:var(--yuuka-tr-fg,inherit);}",
      ".yuuka-tr-inline.yuuka-tr-only.yuuka-tr-bar,.yuuka-tr-inline.yuuka-tr-only.yuuka-tr-tint,.yuuka-tr-inline.yuuka-tr-only.yuuka-tr-underline{border-left:none;background:none;padding:0;text-decoration:none;color:inherit;}",
      ".yuuka-tr-inline a{color:inherit;text-decoration:underline;}",
    ].join("\n");
    (document.head || document.documentElement).appendChild(style);
    return style;
  }

  function parseRgba(colorStr) {
    if (!colorStr) return null;
    const m = colorStr.match(/rgba?\(\s*([\d.]+)[,\s]+([\d.]+)[,\s]+([\d.]+)(?:[,\s/]+([\d.]+))?\s*\)/i);
    if (!m) return null;
    return {
      r: Number(m[1]),
      g: Number(m[2]),
      b: Number(m[3]),
      a: m[4] === undefined ? 1 : Number(m[4]),
    };
  }

  function relativeLuminance(rgb) {
    const ch = [rgb.r, rgb.g, rgb.b].map((v) => {
      const s = v / 255;
      return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    });
    return 0.2126 * ch[0] + 0.7152 * ch[1] + 0.0722 * ch[2];
  }

  function effectiveColors(el) {
    let cur = el;
    let bg = null;
    while (cur && cur.nodeType === 1) {
      const parsed = parseRgba(getComputedStyle(cur).backgroundColor);
      if (parsed && parsed.a > 0.15) {
        bg = parsed;
        break;
      }
      cur = cur.parentElement;
    }
    const darkBg = bg
      ? relativeLuminance(bg) < 0.42
      : (window.matchMedia && window.matchMedia("(prefers-color-scheme: dark)").matches);
    if (darkBg) {
      return {
        fg: "rgba(226, 232, 240, 0.92)",
        bar: "rgba(99, 155, 255, 0.74)",
        bg: "rgba(99, 155, 255, 0.13)",
        ul: "rgba(99, 155, 255, 0.48)",
      };
    }
    return {
      fg: "rgba(30, 41, 59, 0.92)",
      bar: "rgba(37, 99, 235, 0.58)",
      bg: "rgba(37, 99, 235, 0.065)",
      ul: "rgba(37, 99, 235, 0.38)",
    };
  }

  function isSkippedNodeOrAncestor(el) {
    let cur = el;
    while (cur && cur.nodeType === 1) {
      if (SKIP_TAGS.has(cur.tagName)) return true;
      if (cur.hasAttribute("data-yuuka-tr-node") || cur.hasAttribute("data-yuuka-tr-skip")) return true;
      if (cur.isContentEditable) return true;
      cur = cur.parentElement;
    }
    return false;
  }

  function isVisibleLayout(el) {
    const rects = el.getClientRects();
    if (!rects || rects.length === 0) return false;
    const cs = getComputedStyle(el);
    return cs.display !== "none" && cs.visibility !== "hidden";
  }

  function hasMeaningfulText(raw) {
    const trimmed = (raw || "").replace(/\s+/g, " ").trim();
    if (trimmed.length < 2) return false;
    if (URL_ONLY_RE.test(trimmed)) return false;
    return LETTER_RE.test(trimmed);
  }

  function containsBlockChild(el) {
    return !!el.querySelector(BLOCK_SELECTOR);
  }

  function isLeafContainer(el) {
    if (el.querySelector(BLOCK_SELECTOR)) return false;
    if (el.querySelector("div,article,section,ul,ol,table,form,nav,footer")) return false;
    let directText = "";
    for (const child of el.childNodes) {
      if (child.nodeType === 3) {
        directText += child.nodeValue || "";
      }
    }
    return hasMeaningfulText(directText);
  }

  function serializeElement(el) {
    const tags = [];
    let out = "";

    function walk(node, depth) {
      if (node.nodeType === 3) {
        out += node.nodeValue || "";
        return;
      }
      if (node.nodeType !== 1) return;
      if (node.hasAttribute("data-yuuka-tr-node") || node.hasAttribute("data-yuuka-tr-skip")) return;
      const tag = node.tagName;
      if (tag === "BR") {
        out += "\n";
        return;
      }
      if (SKIP_TAGS.has(tag) && tag !== "CODE") return;
      if (INLINE_TAGS.has(tag) && depth <= 2 && tags.length < MAX_INLINE_TAGS) {
        const innerBefore = out.length;
        const attrs = {};
        for (const attr of node.attributes) {
          const name = attr.name.toLowerCase();
          if (SAFE_ATTRS.has(name)) {
            attrs[name] = attr.value;
          } else if (tag === "A" && name === "href" && isSafeHref(attr.value)) {
            attrs.href = attr.value;
          }
        }
        const idx = tags.length;
        tags.push({ tagName: tag.toLowerCase(), attrs });
        const openMarker = "<t" + idx + ">";
        out += openMarker;
        for (const child of node.childNodes) {
          walk(child, depth + 1);
        }
        if (out.length === innerBefore + openMarker.length) {
          out = out.slice(0, innerBefore);
          tags.pop();
        } else {
          out += "</t" + idx + ">";
        }
        return;
      }
      for (const child of node.childNodes) {
        walk(child, depth + 1);
      }
    }

    for (const child of el.childNodes) {
      walk(child, 0);
    }
    const normalized = out.replace(/[ \t\r\f]+/g, " ").replace(/\n{3,}/g, "\n\n").trim();
    return { text: normalized, tags };
  }

  function ensureObserver() {
    if (state.observer || typeof IntersectionObserver === "undefined") return;
    state.observer = new IntersectionObserver(
      (entries) => {
        for (const entry of entries) {
          const id = entry.target.getAttribute("data-yuuka-tr-id");
          if (!id) continue;
          if (entry.isIntersecting) {
            state.visibleIds.add(id);
          } else {
            state.visibleIds.delete(id);
          }
        }
      },
      { rootMargin: "600px 0px" }
    );
  }

  function isEditableInput(el) {
    if (!el || el.nodeType !== 1) return false;
    if (el.tagName === "TEXTAREA") return !el.readOnly && !el.disabled;
    if (el.tagName === "INPUT") {
      const type = (el.getAttribute("type") || "text").toLowerCase();
      return ["text", "search", "email", "url", "tel"].includes(type) && !el.readOnly && !el.disabled;
    }
    return !!el.isContentEditable;
  }

  function toggleBlockOverride(blockId) {
    const rec = state.blocks.get(blockId);
    if (!rec || !state.translated.has(blockId)) return;
    const current = state.perBlockOverride.get(blockId);
    if (current) {
      state.perBlockOverride.delete(blockId);
    } else {
      const target = state.displayMode === "translated" ? "original" : (state.displayMode === "original" ? "translated" : "original");
      state.perBlockOverride.set(blockId, target);
    }
    applyBlockVisibility(rec);
  }

  function findBlockIdFromTarget(target) {
    let cur = target;
    while (cur && cur.nodeType === 1) {
      const id = cur.getAttribute("data-yuuka-tr-id");
      if (id && state.translated.has(id)) return id;
      cur = cur.parentElement;
    }
    return null;
  }

  function onFocusIn(ev) {
    if (isEditableInput(ev.target)) {
      state.lastEditable = ev.target;
    }
  }

  function onDblClick(ev) {
    if (ev.target && ev.target.closest && ev.target.closest("a,button,input,textarea,select")) return;
    const id = findBlockIdFromTarget(ev.target);
    if (id) toggleBlockOverride(id);
  }

  function onTouchStart(ev) {
    if (!ev.touches || ev.touches.length !== 1) return;
    if (ev.target && ev.target.closest && ev.target.closest("a,button,input,textarea,select")) return;
    const id = findBlockIdFromTarget(ev.target);
    if (!id) return;
    const t = ev.touches[0];
    state.touchStart = { x: t.clientX, y: t.clientY, id };
    clearTimeout(state.touchTimer);
    state.touchTimer = setTimeout(() => {
      const pending = state.touchStart;
      state.touchStart = null;
      if (pending) toggleBlockOverride(pending.id);
    }, 520);
  }

  function onTouchMove(ev) {
    if (!state.touchStart || !ev.touches || ev.touches.length !== 1) return;
    const t = ev.touches[0];
    if (Math.hypot(t.clientX - state.touchStart.x, t.clientY - state.touchStart.y) > 10) {
      clearTimeout(state.touchTimer);
      state.touchStart = null;
    }
  }

  function cancelTouch() {
    clearTimeout(state.touchTimer);
    state.touchStart = null;
  }

  function ensureListeners() {
    if (state.listenersInstalled) return;
    state.listenersInstalled = true;
    document.addEventListener("focusin", onFocusIn, true);
    document.addEventListener("dblclick", onDblClick, false);
    document.addEventListener("touchstart", onTouchStart, { passive: true });
    document.addEventListener("touchmove", onTouchMove, { passive: true });
    document.addEventListener("touchend", cancelTouch, { passive: true });
    document.addEventListener("touchcancel", cancelTouch, { passive: true });
  }

  function registerBlock(el) {
    if (el.hasAttribute("data-yuuka-tr-id")) return;
    if (isSkippedNodeOrAncestor(el)) return;
    if (!isVisibleLayout(el)) return;
    if (el.closest("[data-yuuka-tr-id]")) return;
    const serialized = serializeElement(el);
    if (!hasMeaningfulText(serialized.text)) return;
    const id = "t" + state.nextId++;
    const hash = hashText(serialized.text);
    el.setAttribute("data-yuuka-tr-id", id);
    state.blocks.set(id, {
      id,
      el,
      text: serialized.text,
      hash,
      tags: serialized.tags,
      origWrap: null,
      trNode: null,
    });
    state.order.push(id);
    state.pending.add(id);
    ensureObserver();
    if (state.observer) state.observer.observe(el);
    const rect = el.getBoundingClientRect();
    const vh = window.innerHeight || 800;
    if (rect.bottom >= -600 && rect.top <= vh + 600) {
      state.visibleIds.add(id);
    }
  }

  function scanNewNodes() {
    ensureStyle();
    ensureListeners();
    const semantic = document.querySelectorAll(BLOCK_SELECTOR);
    for (const el of semantic) {
      if (containsBlockChild(el)) continue;
      registerBlock(el);
    }
    const leaves = document.querySelectorAll(LEAF_SELECTOR);
    for (const el of leaves) {
      if (el.hasAttribute("data-yuuka-tr-id")) continue;
      if (!isLeafContainer(el)) continue;
      registerBlock(el);
    }
  }

  function applyBlockVisibility(rec) {
    if (!rec.trNode || !rec.origWrap) return;
    const effective = state.perBlockOverride.get(rec.id) || state.displayMode;
    const presetClass = state.stylePreset === "tint"
      ? "yuuka-tr-tint"
      : (state.stylePreset === "underline" ? "yuuka-tr-underline" : "yuuka-tr-bar");
    rec.trNode.className = "yuuka-tr-inline " + presetClass;
    if (effective === "original") {
      rec.origWrap.classList.remove("yuuka-tr-hide");
      rec.trNode.classList.add("yuuka-tr-hide");
      rec.trNode.classList.remove("yuuka-tr-only");
    } else if (effective === "translated") {
      rec.origWrap.classList.add("yuuka-tr-hide");
      rec.trNode.classList.remove("yuuka-tr-hide");
      rec.trNode.classList.add("yuuka-tr-only");
    } else {
      rec.origWrap.classList.remove("yuuka-tr-hide");
      rec.trNode.classList.remove("yuuka-tr-hide");
      rec.trNode.classList.remove("yuuka-tr-only");
    }
  }

  function createSafeInlineElement(spec) {
    const tag = (spec && spec.tagName || "span").toUpperCase();
    const safeTag = INLINE_TAGS.has(tag) ? tag.toLowerCase() : "span";
    const el = document.createElement(safeTag);
    const attrs = spec && spec.attrs || {};
    for (const [k, v] of Object.entries(attrs)) {
      if (SAFE_ATTRS.has(k)) {
        el.setAttribute(k, v);
      } else if (safeTag === "a" && k === "href" && isSafeHref(v)) {
        el.setAttribute("href", v);
      }
    }
    el.setAttribute("data-yuuka-tr-node", "1");
    return el;
  }

  function appendSafeTranslatedContent(container, text, tags) {
    const stack = [container];
    let lastIndex = 0;
    TAG_SPLIT_RE.lastIndex = 0;
    let m;
    while ((m = TAG_SPLIT_RE.exec(text)) !== null) {
      if (m.index > lastIndex) {
        stack[stack.length - 1].appendChild(document.createTextNode(text.slice(lastIndex, m.index)));
      }
      const isClose = m[1] === "/";
      const idx = Number(m[2]);
      if (!isClose && idx >= 0 && idx < tags.length) {
        const inlineEl = createSafeInlineElement(tags[idx]);
        stack[stack.length - 1].appendChild(inlineEl);
        stack.push(inlineEl);
      } else if (isClose && stack.length > 1) {
        stack.pop();
      }
      lastIndex = TAG_SPLIT_RE.lastIndex;
    }
    if (lastIndex < text.length) {
      stack[stack.length - 1].appendChild(document.createTextNode(text.slice(lastIndex)));
    }
  }

  function ensureOriginalWrapped(rec) {
    if (rec.origWrap) return;
    const wrap = document.createElement("span");
    wrap.className = "yuuka-tr-orig";
    wrap.setAttribute("data-yuuka-tr-orig", "1");
    while (rec.el.firstChild) {
      wrap.appendChild(rec.el.firstChild);
    }
    rec.el.appendChild(wrap);
    rec.origWrap = wrap;
  }

  function collectPass1Sample() {
    const headings = [];
    for (const h of document.querySelectorAll("h1,h2,h3")) {
      if (headings.length >= 10) break;
      if (isSkippedNodeOrAncestor(h)) continue;
      const t = (h.innerText || h.textContent || "").replace(/\s+/g, " ").trim();
      if (hasMeaningfulText(t)) headings.push(t.slice(0, 140));
    }
    const samples = [];
    let totalChars = headings.reduce((acc, s) => acc + s.length, 0);
    for (const p of document.querySelectorAll("p,li,blockquote,figcaption,dd")) {
      if (samples.length >= 20 || totalChars >= 3500) break;
      if (isSkippedNodeOrAncestor(p) || !isVisibleLayout(p)) continue;
      const t = (p.innerText || p.textContent || "").replace(/\s+/g, " ").trim();
      if (!hasMeaningfulText(t) || t.length < 12) continue;
      const slice = t.slice(0, Math.min(360, 3500 - totalChars));
      if (!slice) break;
      samples.push(slice);
      totalChars += slice.length;
    }
    return JSON.stringify({
      url: location.href,
      title: (document.title || "").slice(0, 200),
      lang: document.documentElement.lang || "",
      headings,
      samples,
    });
  }

  function scanBlocks(displayMode, stylePreset) {
    if (displayMode) state.displayMode = displayMode;
    if (stylePreset) state.stylePreset = stylePreset;
    scanNewNodes();
    return JSON.stringify({
      total: state.order.length,
      translated: state.translated.size,
      remaining: state.pending.size,
    });
  }

  function drainPriorityBatch(maxBlocks, maxChars) {
    scanNewNodes();
    const limitBlocks = Math.max(1, Number(maxBlocks) || 12);
    const limitChars = Math.max(200, Number(maxChars) || 3200);
    const picked = [];
    let chars = 0;

    function tryPick(id) {
      if (picked.length >= limitBlocks) return false;
      if (!state.pending.has(id)) return true;
      const rec = state.blocks.get(id);
      if (!rec) {
        state.pending.delete(id);
        return true;
      }
      if (picked.length > 0 && chars + rec.text.length > limitChars) return false;
      state.pending.delete(id);
      state.inflight.add(id);
      chars += rec.text.length;
      picked.push({
        id: rec.id,
        text: rec.text,
        hash: rec.hash,
        tagCount: rec.tags.length,
      });
      return true;
    }

    for (const id of state.order) {
      if (state.visibleIds.has(id) && !tryPick(id)) break;
    }
    if (picked.length < limitBlocks && chars < limitChars) {
      for (const id of state.order) {
        if (!state.visibleIds.has(id) && !tryPick(id)) break;
      }
    }

    return JSON.stringify({
      total: state.order.length,
      translated: state.translated.size,
      remaining: state.pending.size,
      items: picked,
    });
  }

  function applyTranslations(itemsJson, displayMode, stylePreset) {
    ensureStyle();
    if (displayMode) state.displayMode = displayMode;
    if (stylePreset) state.stylePreset = stylePreset;
    let items = [];
    try {
      items = typeof itemsJson === "string" ? JSON.parse(itemsJson) : (itemsJson || []);
    } catch (_e) {
      items = [];
    }
    let applied = 0;
    for (const item of items) {
      if (!item || !item.id || typeof item.text !== "string") continue;
      const rec = state.blocks.get(item.id);
      if (!rec) continue;
      state.pending.delete(item.id);
      state.inflight.delete(item.id);
      ensureOriginalWrapped(rec);
      if (!rec.trNode) {
        const node = document.createElement("span");
        node.setAttribute("data-yuuka-tr-node", "1");
        const c = effectiveColors(rec.el);
        node.style.setProperty("--yuuka-tr-fg", c.fg);
        node.style.setProperty("--yuuka-tr-bar", c.bar);
        node.style.setProperty("--yuuka-tr-bg", c.bg);
        node.style.setProperty("--yuuka-tr-ul", c.ul);
        rec.el.appendChild(node);
        rec.trNode = node;
      }
      while (rec.trNode.firstChild) rec.trNode.removeChild(rec.trNode.firstChild);
      appendSafeTranslatedContent(rec.trNode, item.text, rec.tags);
      state.translated.add(item.id);
      applyBlockVisibility(rec);
      applied++;
    }
    return JSON.stringify({
      applied,
      total: state.order.length,
      translated: state.translated.size,
      remaining: state.pending.size,
    });
  }

  function skipIds(idsJson) {
    let ids = [];
    try {
      ids = typeof idsJson === "string" ? JSON.parse(idsJson) : (idsJson || []);
    } catch (_e) {
      ids = [];
    }
    for (const id of ids) {
      state.pending.delete(id);
      state.inflight.delete(id);
      state.skipped.add(id);
    }
    return JSON.stringify({
      total: state.order.length,
      translated: state.translated.size,
      remaining: state.pending.size,
    });
  }

  function setDisplayMode(mode, stylePreset) {
    if (mode) state.displayMode = mode;
    if (stylePreset) state.stylePreset = stylePreset;
    for (const id of state.translated) {
      const rec = state.blocks.get(id);
      if (rec) applyBlockVisibility(rec);
    }
    return "ok";
  }

  function clear() {
    cancelTouch();
    if (state.observer) {
      state.observer.disconnect();
      state.observer = null;
    }
    for (const rec of state.blocks.values()) {
      if (rec.trNode && rec.trNode.parentNode) {
        rec.trNode.parentNode.removeChild(rec.trNode);
      }
      if (rec.origWrap && rec.origWrap.parentNode === rec.el) {
        while (rec.origWrap.firstChild) {
          rec.el.insertBefore(rec.origWrap.firstChild, rec.origWrap);
        }
        rec.el.removeChild(rec.origWrap);
      }
      rec.el.removeAttribute("data-yuuka-tr-id");
    }
    const style = document.getElementById(STYLE_ID);
    if (style && style.parentNode) style.parentNode.removeChild(style);
    if (state.listenersInstalled) {
      document.removeEventListener("focusin", onFocusIn, true);
      document.removeEventListener("dblclick", onDblClick, false);
      document.removeEventListener("touchstart", onTouchStart);
      document.removeEventListener("touchmove", onTouchMove);
      document.removeEventListener("touchend", cancelTouch);
      document.removeEventListener("touchcancel", cancelTouch);
      state.listenersInstalled = false;
    }
    state.blocks.clear();
    state.order = [];
    state.pending.clear();
    state.inflight.clear();
    state.translated.clear();
    state.skipped.clear();
    state.visibleIds.clear();
    state.perBlockOverride.clear();
    state.nextId = 1;
    return "ok";
  }

  function resolveEditable() {
    // Opening the bottom sheet blurs the WebView input, so keep lastEditable from focusin.
    if (isEditableInput(document.activeElement)) return document.activeElement;
    if (state.lastEditable && document.contains(state.lastEditable) && isEditableInput(state.lastEditable)) {
      return state.lastEditable;
    }
    return null;
  }

  function readActiveInput() {
    const el = resolveEditable();
    if (!el) return JSON.stringify({ ok: false, reason: "no_input", text: "" });
    const text = el.isContentEditable ? (el.innerText || el.textContent || "") : (el.value || "");
    return JSON.stringify({ ok: true, text });
  }

  function writeActiveInput(text) {
    const el = resolveEditable();
    if (!el) return JSON.stringify({ ok: false, reason: "no_input" });
    const value = String(text || "");
    if (el.tagName === "TEXTAREA") {
      const setter = Object.getOwnPropertyDescriptor(window.HTMLTextAreaElement.prototype, "value")?.set;
      if (setter) setter.call(el, value); else el.value = value;
      el.dispatchEvent(new Event("input", { bubbles: true }));
      el.dispatchEvent(new Event("change", { bubbles: true }));
      return JSON.stringify({ ok: true });
    }
    if (el.tagName === "INPUT") {
      const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, "value")?.set;
      if (setter) setter.call(el, value); else el.value = value;
      el.dispatchEvent(new Event("input", { bubbles: true }));
      el.dispatchEvent(new Event("change", { bubbles: true }));
      return JSON.stringify({ ok: true });
    }
    if (el.isContentEditable) {
      el.focus();
      let inserted = false;
      try {
        document.execCommand("selectAll", false, null);
        inserted = document.execCommand("insertText", false, value);
      } catch (_e) {
        inserted = false;
      }
      if (!inserted) el.textContent = value;
      el.dispatchEvent(new Event("input", { bubbles: true }));
      el.dispatchEvent(new Event("change", { bubbles: true }));
      return JSON.stringify({ ok: true });
    }
    return JSON.stringify({ ok: false, reason: "unsupported" });
  }

  window.__yuukaTranslate = {
    version: 1,
    collectPass1Sample,
    scanBlocks,
    drainPriorityBatch,
    applyTranslations,
    skipIds,
    setDisplayMode,
    clear,
    readActiveInput,
    writeActiveInput,
  };
  return "ok";
})();
""".trimIndent()

    fun ensureRuntime(): String = RUNTIME_JS

    private fun invoke(call: String): String = "$RUNTIME_JS\n(function(){return $call;})()"

    fun collectPass1Sample(): String =
        invoke("window.__yuukaTranslate.collectPass1Sample()")

    fun scanBlocks(displayMode: TranslateDisplayMode, stylePreset: TranslateStylePreset): String =
        invoke(
            "window.__yuukaTranslate.scanBlocks(${JSONObject.quote(displayMode.wireId)}, ${JSONObject.quote(stylePreset.wireId)})",
        )

    fun drainPriorityBatch(maxBlocks: Int = 12, maxChars: Int = 3200): String =
        invoke("window.__yuukaTranslate.drainPriorityBatch($maxBlocks, $maxChars)")

    fun applyTranslations(
        items: List<Pair<String, String>>,
        displayMode: TranslateDisplayMode,
        stylePreset: TranslateStylePreset,
    ): String {
        val array = JSONArray()
        for ((id, text) in items) {
            array.put(JSONObject().put("id", id).put("text", text))
        }
        return invoke(
            "window.__yuukaTranslate.applyTranslations(${JSONObject.quote(array.toString())}, ${JSONObject.quote(displayMode.wireId)}, ${JSONObject.quote(stylePreset.wireId)})",
        )
    }

    fun skipIds(ids: Collection<String>): String {
        val array = JSONArray()
        for (id in ids) array.put(id)
        return invoke("window.__yuukaTranslate.skipIds(${JSONObject.quote(array.toString())})")
    }

    fun setDisplayMode(displayMode: TranslateDisplayMode, stylePreset: TranslateStylePreset): String =
        invoke(
            "window.__yuukaTranslate.setDisplayMode(${JSONObject.quote(displayMode.wireId)}, ${JSONObject.quote(stylePreset.wireId)})",
        )

    fun clear(): String =
        invoke("window.__yuukaTranslate.clear()")

    fun readActiveInput(): String =
        invoke("window.__yuukaTranslate.readActiveInput()")

    fun writeActiveInput(text: String): String =
        invoke("window.__yuukaTranslate.writeActiveInput(${JSONObject.quote(text)})")
}
