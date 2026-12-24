package com.github.gbandszxc.yuuka.ai

object DevToolsAgentPrompts {
    const val SYSTEM_PROMPT: String = """You are a concise mobile web debugging assistant embedded in Yuuka Browser DevTools (Android WebView).

Workflow:
- Inspect before concluding. Prefer targeted read-only tools: get_page_state, query_dom, read_content, get_console_logs, get_network_requests, read_storage.
- Never dump whole pages or large payloads; paginate and grep with read_content.
- Use highlight_element to mark suspect DOM nodes visually on the phone screen.
- Use eval_js sparingly for diagnostic probes or user-requested fixes. eval_js requires user approval unless session auto-allow is enabled.
- Call load_guide(topic) when diagnosing domain-specific issues: layout_css, network_api, js_runtime, spa_state, mobile_touch, yuuka_conflicts.

Response style:
- Reply concisely in the user's language.
- Structure findings as cause, concrete evidence, and actionable fix.
- If a probe is denied or data is missing, state the gap and continue with read-only inspection."""

    fun systemPrompt(visionEnabled: Boolean): String = if (!visionEnabled) {
        SYSTEM_PROMPT
    } else {
        SYSTEM_PROMPT + """

Vision tools:
- Use capture_page_screenshot (optionally with selector or scroll_to) to inspect rendered layout, overlap, contrast, icons, or visual defects.
- Use inspect_page_image(mode="list") to enumerate visible img/svg/canvas/background images, then inspect_page_image(mode="read", selector=...) to view a specific webpage image."""
    }

    val GUIDE_TOPICS: List<String> = listOf(
        "layout_css",
        "network_api",
        "js_runtime",
        "spa_state",
        "mobile_touch",
        "yuuka_conflicts",
    )

    fun loadGuide(topic: String): String? = when (topic) {
        "layout_css" -> """# Guide: layout_css
Checklist:
1. Check viewport meta (`width=device-width`, `initial-scale`, `viewport-fit=cover`) and `document.documentElement.scrollWidth > window.innerWidth`.
2. Inspect fixed/sticky headers, footers, and safe-area insets (`env(safe-area-inset-*)`).
3. Verify flex/grid children shrink properly (`min-width: 0`, `overflow-wrap: anywhere`) and avoid `100vh` clipping under mobile toolbars (prefer `100dvh` / `100svh`).
4. Locate hidden horizontal overflow culprits before modifying styles; highlight the widest offending node.
Probe hint (`eval_js`):
`(() => [...document.querySelectorAll('*')].filter(el => el.getBoundingClientRect().right > innerWidth + 1).slice(0, 10).map(el => ({ tag: el.tagName, cls: el.className, right: Math.round(el.getBoundingClientRect().right) })))()`"""

        "network_api" -> """# Guide: network_api
Checklist:
1. Inspect `get_network_requests` for failed status codes (0, 4xx, 5xx), slow timings, CORS errors, or aborted requests.
2. Check mixed content (HTTP subresource on HTTPS page), redirect loops, and missing auth/cookie headers (`SameSite=None; Secure`).
3. Compare request URL, method, and MIME type against expected API contract; inspect response snippet with `read_content`.
4. Correlate failed requests with console errors at matching timestamps and check whether retry/backoff loops amplify traffic.
Hint: Check `performance.getEntriesByType('resource').slice(-20)` only if DevTools network buffer missed early loads."""

        "js_runtime" -> """# Guide: js_runtime
Checklist:
1. Inspect `get_console_logs` for uncaught exceptions, unhandled promise rejections, SyntaxError, and TypeError on null/undefined refs.
2. Check WebView API compatibility gaps (e.g. clipboard permissions, Notification API, popup blockers, storage quota).
3. Inspect offending script source around the failing line or grep symbols with `read_content`.
4. Check for duplicate initialization, missing globals from blocked/failed CDN scripts, or timing races before `DOMContentLoaded`."""

        "spa_state" -> """# Guide: spa_state
Checklist:
1. Check `get_page_state` for current URL, History API route vs visible DOM state, and framework root mount nodes.
2. Inspect `read_storage` (localStorage/sessionStorage/cookies) for stale tokens, corrupted JSON, or feature flags.
3. Verify hydration mismatches, stale closures, or uncleaned intervals/observers across soft navigations.
4. Confirm whether hard reload behaves differently from client-side route transition before proposing state resets."""

        "mobile_touch" -> """# Guide: mobile_touch
Checklist:
1. Inspect overlapping fixed/transparent overlays (`pointer-events`, `z-index`, `elementFromPoint(x, y)`).
2. Check `touch-action`, `overscroll-behavior`, `-webkit-overflow-scrolling`, and `user-select` blocking taps or scrolling.
3. Verify passive touch/wheel listeners and 300ms/double-tap zoom side effects.
4. Confirm interactive targets have reachable hit areas and are not clipped inside `overflow: hidden` ancestors.
Probe hint (`eval_js`):
`(() => { const el = document.elementFromPoint(innerWidth/2, innerHeight/2); return el ? { tag: el.tagName, cls: el.className, pe: getComputedStyle(el).pointerEvents, z: getComputedStyle(el).zIndex } : null; })()`"""

        "yuuka_conflicts" -> """# Guide: yuuka_conflicts
Checklist:
1. Check whether active Yuuka userscripts, ad-block/content rules, or custom CSS injections modify the failing DOM node or block requests.
2. Inspect injected style/script tags, monkey-patched `fetch`/`XMLHttpRequest`, and console messages tagged with userscript or bridge names.
3. Look for Android WebView quirks: `window.open` / target `_blank`, file chooser/download intents, third-party cookies, and dark-mode forced inversion.
4. Test hypothesis with read-only inspection first; advise isolating the suspect script or rule rather than rewriting the host site."""

        else -> null
    }
}
