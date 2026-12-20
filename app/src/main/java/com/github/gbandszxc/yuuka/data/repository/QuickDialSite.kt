package com.github.gbandszxc.yuuka.data.repository

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.github.gbandszxc.yuuka.data.bookmark.BookmarkHtmlCodec
import com.github.gbandszxc.yuuka.data.net.SharedHttp
import com.github.gbandszxc.yuuka.data.net.SharedHttp.readBodyBytesCapped
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

internal object QuickDialSite {
    private val client by lazy {
        SharedHttp.client.newBuilder().callTimeout(5, TimeUnit.SECONDS).followSslRedirects(false).build()
    }

    fun address(input: String): HttpUrl? {
        val url = input.trim()
        if (url.startsWith(HomeQuickDialPresets.SCHEME_PREFIX)) return null
        val target = if ("://" in url) url else "https://$url"
        return target.toHttpUrlOrNull()?.takeIf { it.username.isEmpty() && it.password.isEmpty() }
    }

    fun fetch(url: HttpUrl): BookmarkHtmlCodec.SiteInfo {
        var base = url
        val info = runCatching {
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                base = response.request.url
                if (response.isSuccessful) BookmarkHtmlCodec.siteInfo(response.readBodyBytesCapped(131072).decodeToString()) else null
            }
        }.getOrNull()
        val declared = info?.icon?.let(base::resolve)
        val icon = listOfNotNull(declared, base.resolve("/favicon.ico")).distinct().firstNotNullOfOrNull { target ->
            if ((base.isHttps && !target.isHttps) || target.username.isNotEmpty() || target.password.isNotEmpty()) {
                return@firstNotNullOfOrNull null
            }
            runCatching {
                client.newCall(Request.Builder().url(target).build()).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val bitmap = decode(response.readBodyBytesCapped(524288)) ?: return@use null
                    val output = ByteArrayOutputStream()
                    if (!bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, output)) return@use null
                    Base64.getEncoder().encodeToString(output.toByteArray())
                }
            }.getOrNull()
        }
        return BookmarkHtmlCodec.SiteInfo(info?.title, icon)
    }

    private const val CUSTOM_PREFIX = "data:image/webp;base64,"
    private const val MAX_IMAGE_BYTES = 16L * 1024 * 1024

    fun downloadIcon(url: HttpUrl): ByteArray {
        val request = Request.Builder().url(url).header("Accept", "image/*").build()
        return client.newCall(request).execute().use { response ->
            check(response.isSuccessful)
            val body = checkNotNull(response.body)
            check(body.contentLength() <= MAX_IMAGE_BYTES)
            response.readBodyBytesCapped(MAX_IMAGE_BYTES).also {
                check(it.isNotEmpty())
            }
        }
    }

    fun customIcon(bytes: ByteArray): String = CUSTOM_PREFIX + Base64.getEncoder().encodeToString(bytes)

    fun isCustom(icon: String?): Boolean = icon?.startsWith(CUSTOM_PREFIX) == true

    fun decodeIcon(encoded: String): Bitmap? = runCatching {
        decode(Base64.getDecoder().decode(encoded.removePrefix(CUSTOM_PREFIX)), if (isCustom(encoded)) 200 else 96)
    }.getOrNull()

    private fun decode(bytes: ByteArray, maxSize: Int = 96): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth !in 1..4096 || options.outHeight !in 1..4096) return null
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (maxOf(options.outWidth, options.outHeight) > maxSize * options.inSampleSize) {
            options.inSampleSize *= 2
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }
}
