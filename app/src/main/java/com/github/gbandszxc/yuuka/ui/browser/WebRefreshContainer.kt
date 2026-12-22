package com.github.gbandszxc.yuuka.ui.browser

import android.content.Context
import android.view.MotionEvent
import android.webkit.WebView
import android.widget.FrameLayout
import kotlin.math.abs

internal class WebRefreshContainer(context: Context) : FrameLayout(context) {
    var feedback: PullFeedback? = null
        set(value) {
            if (field === value) return
            reset()
            field = value
        }

    private class Pull(val view: WebView, val x: Float, val y: Float) {
        val url = view.url
        var progress = 0f
        var checking = false
        var allowed = false
    }

    private var pull: Pull? = null

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val handled = super.dispatchTouchEvent(event)
        val feedback = feedback ?: return handled
        val threshold = feedback.distance.value * resources.displayMetrics.density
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
            current.progress = (dy / threshold).coerceAtLeast(0f)
            if (current.allowed) {
                feedback.drag(current.progress)
            } else if (!current.checking && current.progress >= 0.12f) {
                current.checking = true
                view.checkPage { allowed ->
                    if (pull === current && allowed) {
                        current.allowed = true
                        feedback.drag(current.progress)
                    }
                }
            }
        } else {
            reset()
            if (action == MotionEvent.ACTION_UP && dy >= threshold) {
                view.checkPage { allowed ->
                    if (allowed && feedback === this.feedback && pull == null && view.parent === this && view.isShown &&
                        view.url == current.url && view.atTop()
                    ) view.reload()
                }
            }
        }
        return handled
    }

    private fun reset() {
        pull = null
        feedback?.release()
    }

    private fun WebView.atTop() = progress == 100 && !canScrollVertically(-1)

    private fun WebView.checkPage(result: (Boolean) -> Unit) {
        if (!settings.javaScriptEnabled) result(true)
        else evaluateJavascript("window.__yuukaCanRefresh?.()") { result(it == "true") }
    }
}
