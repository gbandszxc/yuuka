package com.github.gbandszxc.yuuka.ui.browser

import android.content.Context
import android.view.MotionEvent
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.yuukaSystemBarCutoutInsets
import kotlin.math.abs

internal class WebRefreshContainer(context: Context, private val onPull: (Float) -> Unit) : FrameLayout(context) {
    private class Pull(val view: WebView, val x: Float, val y: Float) {
        val url = view.url
        var checking = false
        var allowed = false
    }

    private val threshold = 100 * resources.displayMetrics.density
    private var pull: Pull? = null

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val handled = super.dispatchTouchEvent(event)
        val view = getChildAt(0) as? WebView
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            reset()
            if (handled && view != null && view.atTop()) pull = Pull(view, event.x, event.y)
            return handled
        }
        val current = pull ?: return handled
        val dy = event.y - current.y
        val dx = abs(event.x - current.x)
        if (current.view !== view || !view.atTop() || event.pointerCount != 1 ||
            (maxOf(abs(dy), dx) > threshold * 0.1f && dy < dx * 1.5f)
        ) {
            reset()
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (!current.checking && dy >= threshold * 0.2f) {
                current.checking = true
                view.checkPage { current.allowed = it }
            }
            if (current.allowed) onPull((dy / threshold).coerceIn(0f, 1f))
        } else {
            reset()
            if (action == MotionEvent.ACTION_UP && dy >= threshold) {
                view.checkPage { allowed ->
                    if (allowed && pull == null && view.parent === this && view.isShown &&
                        view.url == current.url && view.atTop()
                    ) view.reload()
                }
            }
        }
        return handled
    }

    private fun reset() {
        pull = null
        onPull(0f)
    }

    private fun WebView.atTop() = progress == 100 && !canScrollVertically(-1)

    private fun WebView.checkPage(result: (Boolean) -> Unit) {
        if (!settings.javaScriptEnabled) result(true)
        else evaluateJavascript("window.__yuukaCanRefresh?.()") { result(it == "true") }
    }
}

@Composable
internal fun BoxScope.WebRefreshIndicator(top: Dp, progress: () -> Float) {
    val colors = LocalYuukaColors.current
    Icon(
        imageVector = YuukaIcons.Refresh,
        contentDescription = null,
        tint = colors.accent,
        modifier = Modifier.align(Alignment.TopCenter).yuukaSystemBarCutoutInsets()
            .padding(top = top + 12.dp)
            .size(40.dp)
            .graphicsLayer {
                val fraction = progress()
                alpha = fraction
                translationY = (fraction - 1f) * size.height
                rotationZ = fraction * 360f
                shadowElevation = 4.dp.toPx()
                shape = CircleShape
            }
            .background(colors.surface, CircleShape)
            .padding(9.dp),
    )
}
