package com.github.gbandszxc.yuuka.browser

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PointF
import android.graphics.Rect
import android.view.PixelCopy
import android.webkit.WebView
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

internal fun WebView.captureImageOrigin(x: Float, y: Float, source: String, deliver: (WebImageOrigin) -> Unit) {
    measurePressedImage(PointF(x, y), source) { origin ->
        if (origin == null) {
            val (left, top) = IntArray(2).also(::getLocationInWindow)
            val px = left + x.roundToInt()
            val py = top + y.roundToInt()
            val radius = (24 * resources.displayMetrics.density).roundToInt()
            val bounds = Rect(px - radius, py - radius, px + radius, py + radius)
            return@measurePressedImage deliver(WebImageOrigin(bounds, 1f, null))
        }
        val bounds = origin.boundsInWindow
        val scale = minOf(1f, 768f / maxOf(bounds.width(), bounds.height()))
        val bitmap = Bitmap.createBitmap(
            (bounds.width() * scale).roundToInt().coerceAtLeast(1),
            (bounds.height() * scale).roundToInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        fun fallback() {
            val thumbnail = runCatching {
                val (left, top) = IntArray(2).also(::getLocationInWindow)
                val canvas = Canvas(bitmap)
                canvas.scale(scale, scale)
                canvas.translate((left - bounds.left - scrollX).toFloat(), (top - bounds.top - scrollY).toFloat())
                draw(canvas)
                bitmap
            }.getOrNull()
            deliver(origin.copy(thumbnail = thumbnail))
        }
        try {
            val request = PixelCopy.Request.Builder.ofWindow(this)
                .setSourceRect(bounds).setDestinationBitmap(bitmap).build()
            PixelCopy.request(request, context.mainExecutor) { result ->
                if (result.status == PixelCopy.SUCCESS) deliver(origin.copy(thumbnail = bitmap)) else fallback()
            }
        } catch (_: IllegalArgumentException) {
            fallback()
        }
    }
}

internal fun WebView.measurePressedImage(
    press: PointF? = null,
    source: String? = null,
    deliver: (WebImageOrigin?) -> Unit,
) {
    val (left, top) = IntArray(2).also(::getLocationInWindow)
    val viewport = Rect(left, top, left + width, top + height)
    if (!settings.javaScriptEnabled || viewport.isEmpty) return deliver(null)
    val lookup = if (press == null) {
        "const img = window.__yuukaPressedImage?.deref();"
    } else {
        """
        const x = ${press.x} / scale + v.offsetLeft, y = ${press.y} / scale + v.offsetTop;
        const stack = document.elementsFromPoint(x, y);
        const src = ${JSONObject.quote(source?.takeUnless { it.startsWith("data:", true) }.orEmpty())};
        const matches = node => {
          if (!(node instanceof HTMLImageElement)) return false;
          if (src && node.currentSrc !== src && node.src !== src) return false;
          const r = node.getBoundingClientRect();
          return x >= r.left && x < r.right && y >= r.top && y < r.bottom;
        };
        const link = stack.find(node => node.matches('a[href]'));
        const img = stack.find(matches) ||
            (link && Array.prototype.find.call(link.querySelectorAll('img'), matches)) ||
            (src && Array.prototype.find.call(document.images, matches)) ||
            stack.find(node => node instanceof HTMLImageElement);
        if (typeof WeakRef === 'function') window.__yuukaPressedImage = img && new WeakRef(img);
        """.trimIndent()
    }
    val script = """
        (() => {
          const v = visualViewport, scale = ${viewport.width()} / v.width;
          $lookup
          if (!img?.isConnected || !img.naturalWidth || !img.naturalHeight) return null;
          const rect = img.getBoundingClientRect(), style = getComputedStyle(img);
          let {left, top, right, bottom} = rect;
          const ratio = img.naturalWidth / img.naturalHeight;
          if (style.objectFit === 'contain' || style.objectFit === 'scale-down') {
            const w = Math.min(rect.width, rect.height * ratio,
                style.objectFit === 'scale-down' ? img.naturalWidth : Infinity);
            left += (rect.width - w) / 2;
            top += (rect.height - w / ratio) / 2;
            right = left + w;
            bottom = top + w / ratio;
          }
          const pixels = () => [(left - v.offsetLeft) * scale, (top - v.offsetTop) * scale,
                               (right - v.offsetLeft) * scale, (bottom - v.offsetTop) * scale];
          const full = pixels();
          const root = document.documentElement;
          const rootStyle = getComputedStyle(root);
          // CSS Overflow §3.3 propagates body overflow to the viewport when the root has visible overflow.
          const bodyScrollsViewport = document.body && rootStyle.overflowX === 'visible' &&
              rootStyle.overflowY === 'visible' && rootStyle.contain === 'none' &&
              getComputedStyle(document.body).contain === 'none';
          for (let parent = img.parentElement; parent && parent !== root; parent = parent.parentElement) {
            if (parent === document.body && bodyScrollsViewport) continue;
            const css = getComputedStyle(parent);
            if (css.display === 'inline' || css.display === 'contents') continue;
            if (css.overflowX === 'visible' && css.overflowY === 'visible') continue;
            const b = parent.getBoundingClientRect();
            if (css.overflowX !== 'visible') { left = Math.max(left, b.left); right = Math.min(right, b.right); }
            if (css.overflowY !== 'visible') { top = Math.max(top, b.top); bottom = Math.min(bottom, b.bottom); }
          }
          return [full, pixels(), ratio];
        })()
    """.trimIndent()
    evaluateJavascript(script) { raw ->
        deliver(runCatching {
            val values = JSONArray(raw)
            fun rect(edges: JSONArray) = Rect(
                left + edges.getDouble(0).roundToInt(), top + edges.getDouble(1).roundToInt(),
                left + edges.getDouble(2).roundToInt(), top + edges.getDouble(3).roundToInt(),
            )
            val full = rect(values.getJSONArray(0))
            val bounds = rect(values.getJSONArray(1))
            val ratio = values.getDouble(2).toFloat()
            require(bounds.intersect(viewport) && !bounds.isEmpty && full.contains(bounds))
            require(ratio.isFinite() && ratio > 0f)
            if (press != null) require(bounds.contains(left + press.x.toInt(), top + press.y.toInt()))
            WebImageOrigin(bounds, ratio, null, full)
        }.getOrNull())
    }
}
