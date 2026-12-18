package com.github.gbandszxc.yuuka.browser

import android.webkit.CookieManager
import android.webkit.WebView
import androidx.webkit.CookieManagerCompat
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.github.gbandszxc.yuuka.data.repository.ClearDataSelection
import java.util.UUID
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal fun WebView.pageCookies(): CookieManager =
    if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
        WebViewCompat.getProfile(this).cookieManager
    } else CookieManager.getInstance()

internal fun ClearDataSelection.fullSiteDomain(page: HttpUrl, supported: Boolean): String? =
    if (clearsAllSiteContent && supported) page.topPrivateDomain() ?: page.host else null

internal suspend fun WebView.clearSiteData(page: HttpUrl, selection: ClearDataSelection): Boolean {
    if (selection.clearFormData) clearFormData()
    if (selection.clearsAllSiteContent && WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) {
        val storage = if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            WebViewCompat.getProfile(this).webStorage
        } else android.webkit.WebStorage.getInstance()
        return withTimeoutOrNull(10000) {
            suspendCancellableCoroutine { continuation ->
                WebStorageCompat.deleteBrowsingDataForSite(storage, page.toString()) { continuation.resume(true) }
            }
        } == true
    }
    val cookiesCleared = !selection.clearCookies || clearPageCookies(page)
    if (!selection.clearSiteStorage && !selection.clearCache) return cookiesCleared
    return clearOriginData(page, selection.clearCache, selection.clearSiteStorage) && cookiesCleared
}

private suspend fun WebView.clearPageCookies(page: HttpUrl): Boolean {
    val manager = pageCookies()
    val address = page.toString()
    val deletions = if (WebViewFeature.isFeatureSupported(WebViewFeature.GET_COOKIE_INFO)) {
        CookieManagerCompat.getCookieInfo(manager, address).mapNotNull {
            val cookie = Cookie.parse(page, it) ?: return@mapNotNull null
            if (';' in cookie.path) return@mapNotNull null
            cookie.name + "=; Max-Age=0; Path=" + cookie.path +
                (if (cookie.hostOnly) "" else "; Domain=" + cookie.domain) +
                (if (page.isHttps) "; Secure" else "") + "; HttpOnly"
        }
    } else {
        legacyCookieDeletions(page, manager.getCookie(address).orEmpty())
    }
    if (deletions.isNotEmpty()) {
        withTimeoutOrNull(5000) {
            suspendCancellableCoroutine<Unit> { continuation ->
                var remaining = deletions.size
                deletions.forEach { cookie ->
                    manager.setCookie(address, cookie) {
                        if (--remaining == 0) continuation.resume(Unit)
                    }
                }
            }
        }
    }
    return manager.getCookie(address).isNullOrBlank()
}

// WebView.clearCache 会清空所有站点，单独清理只访问当前源的 Cache Storage。
private suspend fun WebView.clearOriginData(page: HttpUrl, cache: Boolean, storage: Boolean): Boolean {
    if (url?.toHttpUrlOrNull() != page || !settings.javaScriptEnabled) return false
    val origin = page.newBuilder().username("").password("").encodedPath("/").query(null).fragment(null)
        .build().toString().dropLast(1)
    val key = "__yuukaClear_" + UUID.randomUUID()
    suspend fun evaluate(script: String) = suspendCancellableCoroutine<String?> { cont ->
        evaluateJavascript(script) { cont.resume(it) }
    }
    val script = """
        (() => {
          if (location.origin !== ${JSONObject.quote(origin)}) return false;
          const key = "$key";
          window[key] = 0;
          async function clearStorage() {
            localStorage.clear();
            sessionStorage.clear();
            const dbs = await indexedDB.databases();
            await Promise.all(dbs.map(db => new Promise((resolve, reject) => {
              const request = indexedDB.deleteDatabase(db.name);
              request.onsuccess = resolve;
              request.onerror = request.onblocked = reject;
            })));
          }
          async function clearCaches() {
            if (!window.caches) throw new Error();
            await Promise.all((await caches.keys()).map(name => caches.delete(name)));
          }
          Promise.allSettled([$cache && clearCaches(), $storage && clearStorage()])
            .then(results => { window[key] = results.every(r => r.status === 'fulfilled') ? 1 : -1; });
          return true;
        })()
    """.trimIndent()
    return withTimeoutOrNull(5000) {
        if (evaluate(script) != "true") return@withTimeoutOrNull false
        var status: String?
        do {
            delay(50)
            if (url?.toHttpUrlOrNull() != page) return@withTimeoutOrNull false
            status = evaluate("(() => { const s = window['$key']; if(s) delete window['$key']; return s; })()")
        } while (status == "0")
        status == "1"
    } == true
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
