package com.github.gbandszxc.yuuka.browser

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.webkit.MimeTypeMap
import android.webkit.WebView
import androidx.core.content.FileProvider
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.data.net.SharedHttp
import com.github.gbandszxc.yuuka.data.net.SharedHttp.readBodyBytesCapped
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Call
import okhttp3.Request
import okio.ByteString.Companion.encodeUtf8
import org.json.JSONObject
import org.json.JSONTokener

private const val MAX_BYTES = 32 * 1024 * 1024
private val client by lazy {
    SharedHttp.client.newBuilder().callTimeout(30, TimeUnit.SECONDS).followSslRedirects(false).build()
}

internal fun imageRuleKey(url: String): String =
    url.substringBefore('#').encodeUtf8().sha256().hex()

internal fun WebView.hideMarkedImage(url: String) {
    evaluateJavascript(
        """
        (() => {
          const src = ${JSONObject.quote(url.substringBefore('#'))};
          const hide = () => {
            for (const image of document.images) {
              if ((image.currentSrc || image.src).split('#')[0] === src) {
                image.style.setProperty('display', 'none', 'important');
              }
            }
          };
          hide();
          if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', hide, {once:true});
        })();
        """.trimIndent(), null,
    )
}

internal suspend fun WebView.resolveImageSource(source: String): String {
    if (!source.startsWith("blob:")) return source
    val script = """
        (() => {
          const image = Array.from(document.images).find(i => (i.currentSrc || i.src) === ${JSONObject.quote(source)});
          if (!image || !image.complete || image.naturalWidth * image.naturalHeight > 12000000) return null;
          const canvas = document.createElement('canvas');
          canvas.width = image.naturalWidth;
          canvas.height = image.naturalHeight;
          canvas.getContext('2d').drawImage(image, 0, 0);
          return canvas.toDataURL('image/png');
        })()
    """.trimIndent()
    val result = suspendCancellableCoroutine<String?> { continuation ->
        evaluateJavascript(script) { continuation.resume(it) }
    }
    return (JSONTokener(result.orEmpty()).nextValue() as? String)
        ?.takeIf { it.startsWith("data:image/png;base64,") } ?: error("无法读取图片")
}

private fun WebView.imageCall(url: HttpUrl): Call {
    require(url.username.isEmpty() && url.password.isEmpty())
    val page = this.url?.toHttpUrlOrNull()
    val sameOrigin = page != null && url.host == page.host && url.scheme == page.scheme && url.port == page.port
    val cookies = if (sameOrigin) pageCookies().getCookie(url.toString()) else null
    val request = Request.Builder().url(url).header("User-Agent", settings.userAgentString).apply {
        if (page != null && (!page.isHttps || url.isHttps)) {
            header("Referer", page.resolve("/")!!.newBuilder().username("").password("").build().toString())
        }
        header("Accept", "image/*")
    }.build()
    val session = if (cookies.isNullOrEmpty()) client else client.newBuilder().addNetworkInterceptor { chain ->
        val next = chain.request()
        chain.proceed(if (next.url == url) next.newBuilder().header("Cookie", cookies).build() else next)
    }.build()
    return session.newCall(request)
}

internal suspend fun WebView.imagePreviewBytes(source: String): ByteArray {
    val resolved = resolveImageSource(source)
    val call = resolved.toHttpUrlOrNull()?.let { imageCall(it) }
    return withContext(Dispatchers.IO) {
        if (call == null) return@withContext decodeInlineImage(resolved)
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            continuation.resumeWith(runCatching {
                call.execute().use { response ->
                    check(response.isSuccessful)
                    response.readBodyBytesCapped(MAX_BYTES.toLong())
                }
            })
        }
    }
}

private fun decodeInlineImage(source: String): ByteArray {
    require(source.startsWith("data:image/", true) && source.length <= MAX_BYTES * 2)
    val bytes = checkNotNull(MediaStoreSaver.decodeBase64OrDataUri(source)).bytes
    require(bytes.size <= MAX_BYTES)
    return bytes
}

internal suspend fun transferImage(context: Context, view: WebView, source: String) {
    val call = source.toHttpUrlOrNull()?.let { view.imageCall(it) }
    val file = withContext(Dispatchers.IO) {
        val directory = File(context.cacheDir, "shared-images")
        directory.mkdirs()
        directory.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1) }
            ?.forEach { it.delete() }
        val temp = File.createTempFile("image-", ".tmp", directory)
        try {
            if (call != null) {
                call.execute().use { response ->
                    check(response.isSuccessful)
                    val body = checkNotNull(response.body)
                    check(body.contentLength() <= MAX_BYTES)
                    temp.writeImage(body.byteStream())
                }
            } else {
                temp.writeBytes(decodeInlineImage(source))
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(temp.path, bounds)
            check(bounds.outWidth > 0 && bounds.outHeight > 0)
            val extension = checkNotNull(MimeTypeMap.getSingleton().getExtensionFromMimeType(bounds.outMimeType))
            val image = File(directory, "${temp.nameWithoutExtension}.$extension")
            check(temp.renameTo(image))
            image
        } finally {
            temp.delete()
        }
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val clip = ClipData.newUri(context.contentResolver, context.getString(R.string.image_clip_label), uri)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = context.contentResolver.getType(uri) ?: "image/*"
        clipData = clip
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, context.getString(R.string.image_share_chooser)))
}

private fun File.writeImage(input: InputStream) {
    outputStream().use { output ->
        var total = 0
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            check(total <= MAX_BYTES)
            output.write(buffer, 0, count)
        }
    }
}
