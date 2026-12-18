package com.github.gbandszxc.yuuka.browser

import android.webkit.CookieManager
import android.webkit.WebView
import androidx.webkit.CookieManagerCompat
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal fun WebView.pageCookies(): CookieManager =
    if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
        WebViewCompat.getProfile(this).cookieManager
    } else CookieManager.getInstance()

internal fun WebView.clearSiteData(url: HttpUrl, allData: Boolean, onResult: (String) -> Unit) {
    if (this.url?.toHttpUrlOrNull()?.host != url.host) {
        onResult("网页已变更，请重新打开网站设置")
        return
    }
    fun finish(message: String) {
        if (isAttachedToWindow && this.url?.toHttpUrlOrNull()?.host == url.host) reload()
        onResult(message)
    }
    runCatching {
        if (allData && WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) {
            val storage = if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                WebViewCompat.getProfile(this).webStorage
            } else android.webkit.WebStorage.getInstance()
            WebStorageCompat.deleteBrowsingDataForSite(storage, url.toString()) {
                finish("已清除网站数据")
            }
        } else {
            val manager = pageCookies()
            val address = url.toString()
            val deletions = if (WebViewFeature.isFeatureSupported(WebViewFeature.GET_COOKIE_INFO)) {
                CookieManagerCompat.getCookieInfo(manager, address).mapNotNull {
                    val cookie = Cookie.parse(url, it) ?: return@mapNotNull null
                    if (';' in cookie.path) return@mapNotNull null
                    cookie.name + "=; Max-Age=0; Path=" + cookie.path +
                        (if (cookie.hostOnly) "" else "; Domain=" + cookie.domain) +
                        (if (url.isHttps) "; Secure" else "") + "; HttpOnly"
                }
            } else {
                legacyCookieDeletions(url, manager.getCookie(address).orEmpty())
            }
            if (deletions.isEmpty()) {
                onResult("当前页面没有可清除的 Cookie")
                return
            }
            var remaining = deletions.size
            deletions.forEach { cookie ->
                manager.setCookie(address, cookie) {
                    if (--remaining == 0) {
                        finish(if (manager.getCookie(address).isNullOrBlank()) "已清除当前页面的 Cookie" else "仍有 Cookie 未清除")
                    }
                }
            }
        }
    }.onFailure { onResult("当前内核无法清除此站数据") }
}

// 旧内核只返回当前 URL 的 Cookie 名称，不提供所属域和路径。
internal fun legacyCookieDeletions(url: HttpUrl, header: String): List<String> {
    val names = header.split(';').map { it.substringBefore('=').trim() }.filter { it.isNotEmpty() }.distinct()
    val domains = mutableListOf("")
    val root = url.topPrivateDomain() ?: url.host
    var host = url.host
    while (true) {
        domains += "; Domain=$host"
        if (host == root || !host.endsWith(".$root")) break
        host = host.substringAfter('.')
    }
    val paths = linkedSetOf("/", url.encodedPath)
    url.encodedPath.forEachIndexed { i, c ->
        if (c == '/' && i > 0) {
            paths += url.encodedPath.take(i)
            paths += url.encodedPath.take(i + 1)
        }
    }
    val flags = if (url.isHttps) "; Secure; HttpOnly" else "; HttpOnly"
    return buildList {
        for (path in paths) {
            if (';' in path) continue
            for (name in names) for (domain in domains) {
                if (size >= 2048) return@buildList
                add("$name=; Max-Age=0; Path=$path$domain$flags")
            }
        }
    }
}
