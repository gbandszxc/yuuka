package com.github.gbandszxc.yuuka.browser

import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.github.gbandszxc.yuuka.YuukaApp
import com.github.gbandszxc.yuuka.data.crypto.loginOrigin
import com.github.gbandszxc.yuuka.data.repository.NotificationAccess
import org.json.JSONObject

internal class WebNotifications(private val app: YuukaApp) {
    private data class Binding(val account: String, val origins: Set<String>, val handler: ScriptHandler)
    private val handlers = mutableMapOf<WebView, Binding>()
    private val script by lazy { app.assets.open("web_notification.js").bufferedReader().use { it.readText() } }

    fun detach(view: WebView) {
        val binding = handlers.remove(view) ?: return
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) binding.handler.remove()
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.removeWebMessageListener(view, BRIDGE)
        }
    }

    fun configure(tab: String, view: WebView) {
        val access = app.repository.notificationAccess.value
        val current = handlers[view]
        if (current != null && current.account == access.account && current.origins == access.origins &&
            NotificationAccess.WEB in access.grants && access.account == app.repository.activeAccountId.value) return
        detach(view)
        if (access.account != app.repository.activeAccountId.value || NotificationAccess.WEB !in access.grants ||
            access.origins.isEmpty() || app.tabManager.tabs.value.none { it.id == tab && !it.isIncognito } ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return

        WebViewCompat.addWebMessageListener(view, BRIDGE, access.origins) { source, message, uri, main, _ ->
            val origin = loginOrigin(uri.toString()) ?: return@addWebMessageListener
            val owner = app.repository.activeAccountId.value
            if (owner != access.account || app.tabManager.getLiveWebView(tab) !== source ||
                !app.repository.notificationAccess.value.allowsPage(owner, source.url, origin, main) ||
                message.type != WebMessageCompat.TYPE_STRING) return@addWebMessageListener
            val json = message.data?.takeIf { it.length <= 4096 } ?: return@addWebMessageListener
            val data = runCatching { JSONObject(json) }.getOrNull() ?: return@addWebMessageListener
            app.notifications.page(tab, origin, data.optString("title").take(120), data.optString("body").take(500))
        }
        val handler = WebViewCompat.addDocumentStartJavaScript(view, script, access.origins)
        handlers[view] = Binding(access.account, access.origins, handler)
    }

    private companion object {
        const val BRIDGE = "__yuukaWebNotification"
    }
}
