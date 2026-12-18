package com.github.gbandszxc.yuuka.browser

import android.view.View
import android.webkit.WebView
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.github.gbandszxc.yuuka.data.crypto.SiteLogin
import com.github.gbandszxc.yuuka.data.crypto.loginOrigin
import com.github.gbandszxc.yuuka.data.repository.PasswordState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

class PasswordPrompt(
    val account: String,
    val tab: String,
    val origin: String,
    val choices: List<SiteLogin>,
    val proposed: SiteLogin?,
    val fill: (SiteLogin) -> Unit,
)

class PasswordBridge(private val active: (String, WebView) -> Boolean) {
    private var state = PasswordState("")
    private val pending = MutableStateFlow<PasswordPrompt?>(null)
    val prompt = pending.asStateFlow()
    private val supported = WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)

    fun dismiss() {
        pending.value = null
    }

    fun update(next: PasswordState): Boolean {
        val changed = state.account != next.account || state.enabled != next.enabled || state.locked != next.locked
        state = next
        dismiss()
        return changed
    }

    fun configure(view: WebView) {
        if (!supported) return
        val wasEnabled = view.importantForAutofill == View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        view.importantForAutofill = if (state.enabled) View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            else View.IMPORTANT_FOR_AUTOFILL_AUTO
        if (loginOrigin(view.url) == null) return
        if (state.enabled && !state.locked) view.evaluateJavascript(FORM_SCRIPT, null)
        else if (wasEnabled) view.evaluateJavascript("window.__yuukaLoginAbort?.abort()", null)
    }

    fun attach(tab: String, view: WebView) {
        if (!supported) return
        configure(view)
        WebViewCompat.addWebMessageListener(view, "YuukaLogin", setOf("*")) { source, message, uri, main, reply ->
            if (!main || !state.enabled || !active(tab, source) || pending.value != null) return@addWebMessageListener
            val vault = state.vault ?: return@addWebMessageListener
            val origin = loginOrigin(uri.toString()) ?: return@addWebMessageListener
            if (origin != loginOrigin(source.url) || message.type != WebMessageCompat.TYPE_STRING) return@addWebMessageListener
            val data = message.data?.takeIf { it.length <= 16384 } ?: return@addWebMessageListener
            val saved = vault.logins.filter { it.origin == origin }
            val proposed = if (data == "fill") {
                if (saved.isEmpty()) return@addWebMessageListener
                null
            } else {
                val json = runCatching { JSONObject(data) }.getOrNull() ?: return@addWebMessageListener
                val user = json.optString("user")
                val password = json.optString("password")
                if (password.isEmpty()) return@addWebMessageListener
                val old = saved.firstOrNull { it.username == user }
                if (old?.password == password) return@addWebMessageListener
                old?.edit(user, password) ?: SiteLogin(origin, user, password)
            }
            val current = state
            pending.value = PasswordPrompt(current.account, tab, origin, saved, proposed) { item ->
                if (state === current && item in saved && active(tab, source) && loginOrigin(source.url) == origin) {
                    reply.postMessage(JSONObject().put("user", item.username).put("password", item.password).toString())
                }
            }
        }
    }

    private companion object {
        val FORM_SCRIPT = """
            (() => {
              if (window !== top || location.protocol !== 'https:' || !window.YuukaLogin) return;
              window.__yuukaLoginAbort?.abort();
              const controller = window.__yuukaLoginAbort = new AbortController();
              const options = {capture:true, signal:controller.signal};
              const visible = el => el && !el.disabled && !el.readOnly && el.getClientRects().length > 0;
              const safe = form => !form || new URL(form.action, location.href).protocol === 'https:';
              const user = pw => [...(pw.form || document).querySelectorAll('input')].filter(el =>
                ['text','email','tel'].includes(el.type) && visible(el) &&
                (el.compareDocumentPosition(pw) & Node.DOCUMENT_POSITION_FOLLOWING)).pop();
              const set = (el, value) => {
                if (!el) return;
                Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(el, value);
                for (const type of ['input','change']) el.dispatchEvent(new Event(type, {bubbles:true}));
              };
              document.addEventListener('click', event => {
                const pw = event.target;
                if (!event.isTrusted || pw.type !== 'password' || !visible(pw) ||
                    pw.autocomplete === 'new-password' || !safe(pw.form)) return;
                YuukaLogin.onmessage = event => {
                  if (controller.signal.aborted || !visible(pw) || pw.type !== 'password' || !safe(pw.form)) return;
                  const login = JSON.parse(event.data);
                  set(user(pw), login.user);
                  set(pw, login.password);
                };
                YuukaLogin.postMessage('fill');
              }, options);
              document.addEventListener('submit', event => {
                const form = event.target;
                if (!event.isTrusted || !safe(form)) return;
                const fields = [...form.querySelectorAll('input[type=password]')].filter(visible);
                if (fields.length !== 1 || !fields[0].value) return;
                const pw = fields[0];
                YuukaLogin.postMessage(JSON.stringify({user:user(pw)?.value || '', password:pw.value}));
              }, options);
            })();
        """.trimIndent()
    }
}
