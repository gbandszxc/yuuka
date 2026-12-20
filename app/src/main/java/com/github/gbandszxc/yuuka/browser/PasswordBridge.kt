package com.github.gbandszxc.yuuka.browser

import android.view.View
import android.view.autofill.AutofillManager
import android.webkit.WebView
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.github.gbandszxc.yuuka.data.crypto.SiteLogin
import com.github.gbandszxc.yuuka.data.crypto.loginOrigin
import com.github.gbandszxc.yuuka.data.repository.PasswordState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

internal fun permitsLoginFrame(pageOrigin: String, frameOrigin: String): Boolean {
    val page = pageOrigin.toHttpUrlOrNull() ?: return false
    val frame = frameOrigin.toHttpUrlOrNull() ?: return false
    if (!page.isHttps || !frame.isHttps || page.port != frame.port) return false
    if (page.host == frame.host) return true
    val site = page.topPrivateDomain() ?: return false
    return site == frame.topPrivateDomain()
}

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
    private val supported by lazy(LazyThreadSafetyMode.NONE) {
        WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
    }
    val allowedLan get() = state.allowedLan

    fun formScript(origin: String? = null): String? {
        if (!supported || !state.enabled || state.locked) return null
        if (origin == null || origin.startsWith("https://")) return HTTPS_SCRIPT
        if (':' !in origin && origin in allowedLan) {
            return scriptFor("location.protocol !== 'http:' || location.hostname !== " + JSONObject.quote(origin))
        }
        if (loginOrigin(origin, allowedLan) != origin) return null
        return scriptFor("location.origin !== " + JSONObject.quote(origin))
    }

    fun dismiss() {
        pending.value = null
    }

    fun detach(view: WebView) {
        if (supported) {
            runCatching { WebViewCompat.removeWebMessageListener(view, "YuukaLogin") }
        }
    }

    fun update(next: PasswordState): Boolean {
        val changed = state.account != next.account || state.enabled != next.enabled ||
            state.locked != next.locked || state.allowedLan != next.allowedLan
        state = next
        dismiss()
        return changed
    }

    fun configure(view: WebView, incognito: Boolean = false) {
        val wasEnabled = view.importantForAutofill == View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        view.importantForAutofill = if (state.enabled) View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            else View.IMPORTANT_FOR_AUTOFILL_AUTO
        if (state.enabled && !wasEnabled && view.isAttachedToWindow) {
            view.rootView.context.getSystemService(AutofillManager::class.java)?.cancel()
        }
        if (incognito || !supported) return
        val script = loginOrigin(view.url, allowedLan)?.let(::formScript)
        if (script != null) view.evaluateJavascript(script, null)
        else if (wasEnabled) view.evaluateJavascript("window.__yuukaLoginAbort?.abort()", null)
    }

    fun attach(tab: String, view: WebView) {
        configure(view)
        if (!supported) return
        WebViewCompat.addWebMessageListener(view, "YuukaLogin", setOf("*")) { source, message, uri, main, reply ->
            if (!state.enabled || message.type != WebMessageCompat.TYPE_STRING) return@addWebMessageListener
            val vault = state.vault ?: return@addWebMessageListener
            val origin = loginOrigin(uri.toString(), allowedLan) ?: return@addWebMessageListener
            val page = loginOrigin(source.url, allowedLan) ?: return@addWebMessageListener
            if (main && page != origin) return@addWebMessageListener
            if (!main && !permitsLoginFrame(page, origin)) return@addWebMessageListener
            val data = message.data?.takeIf { it.length <= 16384 } ?: return@addWebMessageListener
            if (!main && data == "frame") {
                reply.postMessage("ready")
                return@addWebMessageListener
            }
            if (!active(tab, source) || pending.value != null) return@addWebMessageListener
            val saved = vault.loginsForOrigin(origin)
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
                if (state === current && item in saved && active(tab, source) && loginOrigin(source.url, allowedLan) == page) {
                    reply.postMessage(JSONObject().put("user", item.username).put("password", item.password).toString())
                }
            }
        }
    }

    private companion object {
        val HTTPS_SCRIPT = scriptFor("location.protocol !== 'https:'")
        fun scriptFor(rejectOrigin: String) = """
            (() => {
              if ($rejectOrigin || !window.YuukaLogin) return;
              let ready = window === top;
              if (!ready && (location.protocol !== 'https:' || parent !== top)) return;
              if (window.__yuukaLoginAbort?.signal?.aborted === false) return;
              const controller = window.__yuukaLoginAbort = new AbortController();
              const options = {capture:true, signal:controller.signal};
              if (!ready) {
                YuukaLogin.onmessage = event => { ready = event.data === 'ready'; };
                YuukaLogin.postMessage('frame');
              }
              const visible = el => el && !el.disabled && el.getClientRects().length > 0 &&
                getComputedStyle(el).visibility === 'visible';
              const safe = form => {
                if (!form || !form.hasAttribute('action')) return true;
                if (location.protocol === 'https:') return /^(https:|javascript:)/i.test(form.action);
                try { return new URL(form.action, location.href).origin === location.origin; }
                catch { return false; }
              };
              const scope = el => el?.closest('[role=dialog],dialog,[role=form]') || document;
              const inputs = (form, el) => form ? [...form.elements] : [...scope(el).querySelectorAll('input')];
              const hint = (el, name) => el.autocomplete?.split(/\s+/).includes(name);
              const buttons = 'button,input[type=submit],input[type=button],[role=button],a';
              const loginLabel = /登\s*[录錄入]|sign[\s_-]*in|log[\s_-]*in|ログイン|로그인/i;
              const alternative = /验证码|短信|扫码|第三方|微信|微博|免密|忘记|注册|passkey|forgot|sign\s*up|(?:in|continue)\s+with\s+(?!password)|でログイン/i;
              const buttonLabel = el => (el.innerText?.trim() || el.value || el.getAttribute('aria-label') ||
                el.getAttribute('data-testid') || el.id || '').trim();
              const otp = el => hint(el, 'one-time-code') || /otp|captcha|verification.?code|验证码/i.test(
                [el.name,el.id,el.placeholder].join(' '));
              const account = el => hint(el,'username') || /email|user|account|phone|login|mobile|邮箱|手机|账[号户]|帐号|メール/i.test(
                [el.type,el.name,el.id,el.placeholder].join(' '));
              const user = (form, pw, trigger) => {
                const fields = inputs(form, pw || trigger).filter(el => ['text','email','tel'].includes(el.type) &&
                  !otp(el) && (!pw || (el.compareDocumentPosition(pw) & Node.DOCUMENT_POSITION_FOLLOWING)));
                const shown = fields.filter(visible).reverse();
                return shown.find(account) || fields.find(el => hint(el,'username') && el.value) ||
                  (pw ? shown[0] : null);
              };
              const canFill = pw => {
                if (pw.type !== 'password' || pw.readOnly || !visible(pw) || otp(pw) || !safe(pw.form)) return false;
                if (!hint(pw,'new-password')) return true;
                const root = pw.form || scope(pw);
                return !!user(pw.form,pw) && [...root.querySelectorAll('input[type=password]')].filter(visible).length === 1 &&
                  [...root.querySelectorAll(buttons)].some(el => visible(el) &&
                    loginLabel.test((el.innerText || el.value || el.getAttribute('aria-label') || '').trim()));
              };
              let previous = '', until = 0;
              const save = (form, target, button) => {
                if (!safe(form)) return;
                const passwords = el => (el.type === 'password' || (el.type === 'text' && hint(el,'current-password'))) &&
                  visible(el) && !otp(el);
                let fields = inputs(form, target || button).filter(passwords);
                if (!fields.length && button && form) {
                  fields = inputs(null, button).filter(passwords);
                }
                const current = fields.filter(el => hint(el,'current-password'));
                const pw = fields.length === 1 ? fields[0] : current.length === 1 ? current[0] : null;
                if (!pw) {
                  const field = user(form, null, target || button);
                  if (field?.value && !fields.length) {
                    previous = field.value;
                    until = performance.now() + 120000;
                  }
                  return;
                }
                if (!pw.value || !safe(pw.form) || (target && target !== pw)) return;
                const username = user(pw.form, pw)?.value || (performance.now() < until ? previous : '');
                YuukaLogin.postMessage(JSON.stringify({user:username, password:pw.value}));
              };
              const set = (el, value) => {
                if (!el) return;
                Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(el, value);
                for (const type of ['input','change']) el.dispatchEvent(new Event(type, {bubbles:true}));
              };
              window.addEventListener('click', event => {
                if (!ready || !event.isTrusted) return;
                const pw = event.target;
                if (!(pw instanceof Element)) return;
                const button = pw.closest(buttons);
                if (button) {
                  const label = buttonLabel(button);
                  if (!alternative.test(label) && (loginLabel.test(label) || /^(继\s*续|下一步|next|continue|次へ)$/i.test(label))) {
                    save(button.form || button.closest('form'), null, button);
                  }
                  return;
                }
                if (pw.matches('div,span') && pw.childElementCount <= 1 &&
                    /^(立即|确认)?登\s*[录錄入]$|^(sign\s*in|log\s*in|ログイン|로그인)$/i.test(pw.textContent.trim())) {
                  save(pw.closest('form'), null, pw);
                  return;
                }
                if (!canFill(pw)) return;
                YuukaLogin.onmessage = event => {
                  if (controller.signal.aborted || !canFill(pw)) return;
                  const login = JSON.parse(event.data);
                  const field = user(pw.form, pw);
                  if (visible(field) && !field.readOnly) set(field, login.user);
                  set(pw, login.password);
                };
                YuukaLogin.postMessage('fill');
              }, options);
              window.addEventListener('keydown', event => {
                const field = event.target;
                if (ready && event.isTrusted && !event.isComposing && event.key === 'Enter' &&
                    field instanceof HTMLInputElement && !otp(field) &&
                    (field.type === 'password' || hint(field,'current-password') || account(field)))
                  save(field.form, field);
              }, options);
              window.addEventListener('submit', event => {
                if (!ready || !event.isTrusted || !(event.target instanceof HTMLFormElement)) return;
                if (event.submitter && alternative.test(buttonLabel(event.submitter))) return;
                save(event.target);
              }, options);
            })();
        """.trimIndent()
    }
}
