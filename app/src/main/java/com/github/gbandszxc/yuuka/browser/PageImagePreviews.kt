package com.github.gbandszxc.yuuka.browser

import android.graphics.ImageDecoder
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import android.webkit.WebView
import java.nio.ByteBuffer
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class WebImagePreview internal constructor(
    val source: String,
    cached: Drawable?,
    private val load: (WebImagePreview) -> Unit,
) {
    internal val state = MutableStateFlow(cached?.let { Result.success(it) })
    val result = state.asStateFlow()

    fun retry() {
        if (state.value?.isFailure == true) load(this)
    }
}

internal class ImagePreviewCache {
    private data class Key(val owner: Any, val source: String)
    data class Decoded(val drawable: Drawable, val size: Int)

    private val entries = object : LruCache<Key, Decoded>(32 * 1024 * 1024) {
        override fun sizeOf(key: Key, value: Decoded) = value.size.coerceAtLeast(64 * 1024)
    }

    fun get(owner: Any, source: String) = entries.get(Key(owner, source))?.drawable

    fun put(owner: Any, source: String, decoded: Decoded) {
        if (decoded.size in 1..entries.maxSize()) entries.put(Key(owner, source), decoded)
    }

    fun removePage(owner: Any) {
        if (entries.size() == 0) return
        entries.snapshot().keys.filter { it.owner === owner }.forEach(entries::remove)
    }

    fun clear() = entries.evictAll()
}

internal class PageImagePreviews(
    private val view: WebView,
    private val scope: CoroutineScope,
    private val cache: ImagePreviewCache,
) {
    private data class Pending(val preview: WebImagePreview, val job: Job)

    private val owner = Any()
    private var pending: Pending? = null

    fun request(source: String): WebImagePreview? {
        val remote = source.toHttpUrlOrNull() != null
        if (!remote && !source.startsWith("data:image/", true) && !source.startsWith("blob:")) return null
        pending?.preview?.takeIf { it.source == source }?.let { return it }
        cancelPending()
        val cached = if (remote) cache.get(owner, source) else null
        val preview = WebImagePreview(source, cached) { load(it, remote) }
        if (cached == null) load(preview, remote)
        return preview
    }

    private fun load(preview: WebImagePreview, remote: Boolean) {
        preview.state.value = null
        val maxEdge = maxOf(view.rootView.width, view.rootView.height).coerceIn(720, 2560)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val bytes = view.imagePreviewBytes(preview.source)
                val decoded = withContext(Dispatchers.Default) { decode(bytes, maxEdge) }
                if (remote) cache.put(owner, preview.source, decoded)
                preview.state.value = Result.success(decoded.drawable)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                preview.state.value = Result.failure(failure)
            } finally {
                if (pending?.preview === preview) pending = null
            }
        }
        pending = Pending(preview, job)
        job.start()
    }

    private fun cancelPending() {
        pending?.job?.cancel()
        pending = null
    }

    fun clear() {
        cancelPending()
        cache.removePage(owner)
    }

    private fun decode(bytes: ByteArray, maxEdge: Int): ImagePreviewCache.Decoded {
        val drawable = ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            val width = info.size.width
            val height = info.size.height
            val scale = maxEdge.toFloat() / maxOf(width, height)
            if (scale < 1f) {
                decoder.setTargetSize((width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1))
            }
        }
        val size = if (drawable is BitmapDrawable) drawable.bitmap.allocationByteCount
            else bytes.size + drawable.intrinsicWidth * drawable.intrinsicHeight * 8
        return ImagePreviewCache.Decoded(drawable, size)
    }
}
